package io.github.thethreedays.singboxclient.session

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import io.github.thethreedays.singboxclient.HangxianApp
import io.github.thethreedays.singboxclient.MemoryCipher
import io.github.thethreedays.singboxclient.MemoryHangxianApp
import io.github.thethreedays.singboxclient.core.BoxEngine
import io.github.thethreedays.singboxclient.core.EngineCapabilities
import io.github.thethreedays.singboxclient.core.EngineState
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.LiveConnection
import io.github.thethreedays.singboxclient.core.TrafficSample
import io.github.thethreedays.singboxclient.core.UrlTestResult
import io.github.thethreedays.singboxclient.pumpMain
import io.github.thethreedays.singboxclient.storage.BlobNames
import io.github.thethreedays.singboxclient.storage.SecureBlobStore
import io.github.thethreedays.singboxclient.subscription.ProfileBook
import io.github.thethreedays.singboxclient.subscription.ProfileCodec
import io.github.thethreedays.singboxclient.subscription.ProfileSnapshot
import io.github.thethreedays.singboxclient.subscription.StoredProfile
import io.github.thethreedays.singboxclient.subscription.SubscriptionTextParser
import io.github.thethreedays.singboxclient.tunnel.TunnelRuntime
import io.github.thethreedays.singboxclient.tunnel.TunnelVpnService
import io.github.thethreedays.singboxclient.ui.BootConnect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = MemoryHangxianApp::class, sdk = [28])
class AuditFixSessionTest {
    private val uuid = "11111111-1111-1111-1111-111111111111"

    @Test
    fun bootSettingIsVisibleOnlyAfterReady() {
        val app = ApplicationProvider.getApplicationContext<HangxianApp>()
        waitLoaded(app)
        val store = SecureBlobStore(app, MemoryCipher())
        io(store) {
            write(BlobNames.PROFILE, ProfileCodec.encode(ProfileBook(onboarded = true, autoConnectBoot = true)).toByteArray())
        }
        val session = newSession(app, store)
        // Main.immediate 可能在构造返回前就把配置读完。开机广播要等 loaded，不能在这之前看默认 false。
        waitUntil { session.state.value.loaded }
        assertTrue(session.shouldConnectOnBoot())
    }

    @Test
    fun bootReceiverConnectsAfterSavedSettingLoads() {
        val app = ApplicationProvider.getApplicationContext<HangxianApp>()
        waitLoaded(app)
        val store = SecureBlobStore(app, MemoryCipher())
        io(store) {
            write(
                BlobNames.PROFILE,
                ProfileCodec.encode(ProfileBook(onboarded = true, autoConnectBoot = true)).toByteArray(),
            )
        }
        val session = newSession(app, store)
        waitUntil { session.state.value.loaded && session.shouldConnectOnBoot() }
        session.connectOnBoot { }
        waitUntil { session.state.value.message != null }
        val message = session.state.value.message.orEmpty()
        assertTrue(message.contains("libbox") || message.contains("节点") || message.contains("连接"))
        BootConnect().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        pumpMain(80)
    }

    @Test
    fun returningUserKeepsLockAndOnboardingAfterLoad() {
        val app = ApplicationProvider.getApplicationContext<HangxianApp>()
        waitLoaded(app)
        val store = SecureBlobStore(app, MemoryCipher())
        io(store) {
            write(
                BlobNames.PROFILE,
                ProfileCodec.encode(ProfileBook(onboarded = true, appLock = true)).toByteArray(),
            )
        }
        val session = newSession(app, store)
        waitUntil { session.state.value.loaded }
        assertTrue(session.state.value.onboarded)
        assertTrue(session.state.value.appLock)
    }

    @Test
    fun unreadableProfileIsNotTreatedAsFreshInstall() {
        val app = ApplicationProvider.getApplicationContext<HangxianApp>()
        waitLoaded(app)
        val blob = File(app.noBackupFilesDir, BlobNames.PROFILE)
        val garbage = byteArrayOf(9, 8, 7, 6, 5)
        blob.writeBytes(garbage)
        val store = SecureBlobStore(app, MemoryCipher())
        val repository = ProfileRepository(store)
        val loaded = runBlocking(Dispatchers.IO) { repository.load() }
        assertTrue(repository.unreadable)
        assertTrue(loaded.active.nodes.isEmpty())
        val thrown = runBlocking(Dispatchers.IO) {
            runCatching { repository.update { it.copy(onboarded = true) } }.exceptionOrNull()
        }
        assertTrue(thrown is IllegalStateException)
        assertTrue(blob.readBytes().contentEquals(garbage))

        val session = newSession(app, store)
        waitUntil { session.state.value.loaded && session.state.value.message?.contains("无法解密") == true }
        session.completeOnboarding()
        pumpMain(80)
        assertTrue(blob.readBytes().contentEquals(garbage))
    }

    @Test
    fun corruptJsonIsNotTreatedAsFreshInstall() {
        val app = ApplicationProvider.getApplicationContext<HangxianApp>()
        waitLoaded(app)
        val store = SecureBlobStore(app, MemoryCipher())
        io(store) { write(BlobNames.PROFILE, "{not-json".toByteArray()) }
        val repository = ProfileRepository(store)
        runBlocking(Dispatchers.IO) { repository.load() }
        assertTrue(repository.unreadable)
        val session = newSession(app, store)
        waitUntil { session.state.value.loaded && session.state.value.message?.contains("无法解密") == true }
        assertFalse(session.state.value.onboarded)
    }

    @Test
    fun connectFailureSurfacesMessage() {
        val app = ApplicationProvider.getApplicationContext<HangxianApp>()
        waitLoaded(app)
        val session = app.session
        session.connect()
        waitUntil { session.state.value.message != null }
        val message = session.state.value.message.orEmpty()
        assertTrue(message.contains("libbox") || message.contains("节点") || message.contains("连接"))
    }

    @Test
    fun connectCatchesConfigErrors() {
        val app = ApplicationProvider.getApplicationContext<HangxianApp>()
        waitLoaded(app)
        if (app.session.state.value.libboxLinked) {
            val node = SubscriptionTextParser.parse("vless://$uuid@a.example:443?encryption=none&security=tls#a").nodes.single()
            val store = SecureBlobStore(app, MemoryCipher())
            io(store) {
                write(
                    BlobNames.PROFILE,
                    ProfileCodec.encode(
                        ProfileBook(
                            onboarded = true,
                            profiles = listOf(
                                StoredProfile(
                                    snapshot = ProfileSnapshot(
                                        nodes = listOf(node),
                                        useRawConfig = true,
                                        rawConfig = "not-json",
                                    ),
                                ),
                            ),
                        ),
                    ).toByteArray(),
                )
            }
            val session = newSession(app, store)
            waitUntil { session.state.value.loaded }
            session.connect()
            waitUntil { session.state.value.message != null }
            assertTrue(session.state.value.message!!.isNotBlank())
        } else {
            app.session.connect()
            waitUntil { app.session.state.value.message?.contains("libbox") == true }
        }
    }

    @Test
    fun selectingNodeWhileStartedRewritesActiveConfig() {
        val app = ApplicationProvider.getApplicationContext<HangxianApp>()
        waitLoaded(app)
        val first = SubscriptionTextParser.parse("vless://$uuid@a.example:443?encryption=none&security=tls#a").nodes.single()
        val second = SubscriptionTextParser.parse("vless://$uuid@b.example:443?encryption=none&security=tls#b").nodes.single()
        val store = SecureBlobStore(app, MemoryCipher())
        io(store) {
            write(
                BlobNames.PROFILE,
                ProfileCodec.encode(
                    ProfileBook(
                        onboarded = true,
                        profiles = listOf(
                            StoredProfile(snapshot = ProfileSnapshot(nodes = listOf(first, second), selectedNodeId = first.id)),
                        ),
                    ),
                ).toByteArray(),
            )
        }
        val session = newSession(app, store)
        waitUntil { session.state.value.loaded }
        val engine = FakeSelectEngine(selectOk = true)
        TunnelRuntime.activeEngine = engine
        TunnelRuntime.state.value = EngineState(EngineStatus.Started)
        session.select(second.id)
        waitUntil { engine.selected == second.tag }
        val config = runBlocking(Dispatchers.IO) { store.read(BlobNames.ACTIVE_CONFIG) }!!.toString(Charsets.UTF_8)
        assertTrue(config.contains("\"default\":\"${second.tag}\""))
        assertEquals(second.tag, engine.selected)
        TunnelRuntime.activeEngine = null
        TunnelRuntime.state.value = EngineState(EngineStatus.Stopped)
    }

    @Test
    fun selectingNodeFallsBackToRecoverWhenSelectFails() {
        val app = ApplicationProvider.getApplicationContext<HangxianApp>()
        waitLoaded(app)
        val first = SubscriptionTextParser.parse("vless://$uuid@a.example:443?encryption=none&security=tls#a").nodes.single()
        val second = SubscriptionTextParser.parse("vless://$uuid@b.example:443?encryption=none&security=tls#b").nodes.single()
        val store = SecureBlobStore(app, MemoryCipher())
        io(store) {
            write(
                BlobNames.PROFILE,
                ProfileCodec.encode(
                    ProfileBook(
                        onboarded = true,
                        profiles = listOf(
                            StoredProfile(snapshot = ProfileSnapshot(nodes = listOf(first, second), selectedNodeId = first.id)),
                        ),
                    ),
                ).toByteArray(),
            )
        }
        val session = newSession(app, store)
        waitUntil { session.state.value.loaded }
        val engine = FakeSelectEngine(selectOk = false)
        TunnelRuntime.activeEngine = engine
        TunnelRuntime.state.value = EngineState(EngineStatus.Started)
        while (shadowOf(app).nextStartedService != null) {
            // 丢掉启动阶段留下的服务 Intent，只看这次切节点有没有发出恢复。
        }
        session.select(second.id)
        waitUntil {
            runBlocking(Dispatchers.IO) { store.read(BlobNames.ACTIVE_CONFIG) }
                ?.toString(Charsets.UTF_8)
                ?.contains("\"default\":\"${second.tag}\"") == true
        }
        var recovered = false
        val deadline = System.currentTimeMillis() + 4_000
        while (!recovered && System.currentTimeMillis() < deadline) {
            pumpMain(20)
            while (true) {
                val started = shadowOf(app).nextStartedService ?: break
                if (started.action == TunnelVpnService.ACTION_RECOVER) recovered = true
            }
        }
        assertTrue(recovered)
        TunnelRuntime.activeEngine = null
        TunnelRuntime.state.value = EngineState(EngineStatus.Stopped)
    }

    @Test
    fun notificationsDeniedSurfacesInApp() {
        val app = ApplicationProvider.getApplicationContext<HangxianApp>()
        waitLoaded(app)
        app.session.noteNotificationsDenied()
        waitUntil { app.session.state.value.message?.contains("通知权限") == true }
    }

    @Test
    fun maintenanceRetryPolicy() {
        assertEquals(
            androidx.work.ListenableWorker.Result.retry(),
            maintenanceResult(java.net.UnknownHostException("x")),
        )
        assertEquals(
            androidx.work.ListenableWorker.Result.retry(),
            maintenanceResult(IOException("offline")),
        )
        assertEquals(
            androidx.work.ListenableWorker.Result.success(),
            maintenanceResult(IllegalArgumentException("bad")),
        )
        assertEquals(
            androidx.work.ListenableWorker.Result.success(),
            maintenanceResult(IllegalStateException("本地配置无法解密")),
        )
    }

    private fun newSession(app: HangxianApp, store: SecureBlobStore): SessionController {
        return SessionController(
            appContext = app,
            repository = ProfileRepository(store),
            store = store,
            http = HttpsSubscriptionClient(),
            logs = LogHub(32),
            rules = RuleSetFiles(app),
            panelRepository = PanelRepository(store),
            panelHttp = PanelHttp(),
        )
    }

    private fun io(store: SecureBlobStore, block: suspend SecureBlobStore.() -> Unit) {
        runBlocking(Dispatchers.IO) { store.block() }
    }

    private fun waitLoaded(app: HangxianApp) {
        waitUntil { app.session.state.value.loaded }
    }

    private fun waitUntil(predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 4_000
        while (!predicate() && System.currentTimeMillis() < deadline) {
            pumpMain(20)
        }
        assertTrue(predicate())
    }
}

private class FakeSelectEngine(private val selectOk: Boolean) : BoxEngine {
    override val capabilities = EngineCapabilities(libboxLinked = true, urlTest = true, traffic = true)
    private val states = MutableStateFlow(EngineState(EngineStatus.Started))
    override val state = states.asStateFlow()
    override val urlTestResults = MutableSharedFlow<UrlTestResult>().asSharedFlow()
    override val traffic = MutableStateFlow(TrafficSample())
    override val connections = MutableStateFlow(emptyList<LiveConnection>())
    var selected: String? = null
    override suspend fun start(configJson: String) = Unit
    override suspend fun reload(configJson: String) = Unit
    override suspend fun stop() = Unit
    override suspend fun urlTest(outboundTag: String) = false
    override suspend fun closeConnection(id: String) = false
    override suspend fun selectOutbound(group: String, outbound: String): Boolean {
        selected = outbound
        return selectOk && group == "proxy"
    }
}
