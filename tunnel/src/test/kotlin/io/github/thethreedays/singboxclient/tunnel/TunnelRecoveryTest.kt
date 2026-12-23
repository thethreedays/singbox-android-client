package io.github.thethreedays.singboxclient.tunnel

import io.github.thethreedays.singboxclient.core.BoxEngine
import io.github.thethreedays.singboxclient.core.EngineCapabilities
import io.github.thethreedays.singboxclient.core.EngineState
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.LiveConnection
import io.github.thethreedays.singboxclient.core.TrafficSample
import io.github.thethreedays.singboxclient.core.UrlTestResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34])
class TunnelRecoveryTest {
    @Test
    fun recoverRebindsTrafficCollectorToNewEngine() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val seen = CopyOnWriteArrayList<Pair<String, Long>>()
        val watch = EngineWatch(scope) { engine ->
            scope.launch {
                engine.traffic.collect { sample ->
                    seen += (engine as FakeEngine).name to sample.downTotal
                }
            }
        }
        val first = FakeEngine("first")
        val second = FakeEngine("second")
        watch.bind(first)
        first.samples.value = TrafficSample(downTotal = 11)
        watch.bind(second)
        second.samples.value = TrafficSample(downTotal = 22)
        first.samples.value = TrafficSample(downTotal = 33)
        assertTrue(seen.contains("first" to 11L))
        assertTrue(seen.contains("second" to 22L))
        assertEquals(false, seen.contains("first" to 33L))
        watch.bind(null)
        second.samples.value = TrafficSample(downTotal = 44)
        assertEquals(false, seen.contains("second" to 44L))
        scope.cancel()
    }

    @Test
    fun proxyBridgeRefusesTunAndDoesNotNeedVpnProtect() {
        val service = Robolectric.buildService(TunnelProxyService::class.java).create().get()
        val bridge = ProxyBridge(service)
        assertTrue(bridge.protect(3))
        val failed = runCatching {
            bridge.establish(
                io.github.thethreedays.singboxclient.core.TunSpec(
                    mtu = 1500,
                    addresses = emptyList(),
                    routes = emptyList(),
                ),
            )
        }
        assertTrue(failed.isFailure)
        assertEquals("本地代理 127.0.0.1:7890", TunnelProxyService.proxyNotice("""{"inbounds":[{"listen":"127.0.0.1","listen_port":7890}]}"""))
        assertEquals("本地代理 0.0.0.0:7890", TunnelProxyService.proxyNotice("""{"inbounds":[{"listen":"0.0.0.0","listen_port":7890}]}"""))
    }

    @Test
    fun tunEstablisherCloseIsIdempotent() {
        val service = Robolectric.buildService(android.net.VpnService::class.java).create().get()
        val establisher = TunEstablisher(service)
        establisher.close()
        establisher.close()
    }
}

private class FakeEngine(val name: String) : BoxEngine {
    override val capabilities = EngineCapabilities(libboxLinked = true, urlTest = true, traffic = true)
    private val states = MutableStateFlow(EngineState(EngineStatus.Started))
    override val state = states.asStateFlow()
    override val urlTestResults = MutableSharedFlow<UrlTestResult>().asSharedFlow()
    val samples = MutableStateFlow(TrafficSample())
    override val traffic = samples.asStateFlow()
    override val connections = MutableStateFlow(emptyList<LiveConnection>())
    override suspend fun start(configJson: String) = Unit
    override suspend fun reload(configJson: String) = Unit
    override suspend fun stop() {
        states.value = EngineState(EngineStatus.Stopped)
    }
    override suspend fun urlTest(outboundTag: String) = false
    override suspend fun closeConnection(id: String) = false
}
