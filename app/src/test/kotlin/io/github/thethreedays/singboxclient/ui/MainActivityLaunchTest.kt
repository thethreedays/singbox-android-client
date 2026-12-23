package io.github.thethreedays.singboxclient.ui

import android.content.ComponentName
import android.content.Intent
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import io.github.thethreedays.singboxclient.HangxianApp
import io.github.thethreedays.singboxclient.pumpMain
import io.github.thethreedays.singboxclient.tunnel.TunnelControlService
import io.github.thethreedays.singboxclient.tunnel.TunnelMessages
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 冷启动必须能走完 Application.onCreate、会话加载和 MainActivity 首帧。
 * 真机上的闪退如果出在这条路径上，这里会直接失败并留下栈。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = HangxianApp::class, sdk = [26, 28, 34, 35])
class MainActivityLaunchTest {
    @Test
    fun coldStartCreatesSessionAndShowsMainActivity() {
        val app = ApplicationProvider.getApplicationContext<HangxianApp>()
        assertTrue(app.sessionReady())

        val service = Robolectric.buildService(TunnelControlService::class.java).create().get()
        val binder = service.onBind(Intent(TunnelMessages.ACTION))
        assertNotNull(binder)
        shadowOf(app).setComponentNameAndServiceForBindService(
            ComponentName(app, TunnelControlService::class.java),
            binder,
        )

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val deadline = System.currentTimeMillis() + 5_000
        while ((!app.session.state.value.loaded || app.session.state.value.busy) && System.currentTimeMillis() < deadline) {
            pumpMain(20)
        }
        pumpMain(50)

        val crashLog = File(app.noBackupFilesDir, "crash.log")
        assertFalse("startup wrote crash.log: ${crashLog.takeIf { it.exists() }?.readText()}", crashLog.exists())
        assertFalse(app.session.state.value.busy)
        assertTrue(app.session.state.value.loaded)
        assertTrue(app.session.state.value.panelNotices.isEmpty())
        assertFalse(activity.isFinishing)
        assertFalse(activity.isDestroyed)
        assertNotNull(activity.window.decorView)
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        assertTrue(content.childCount > 0)

        controller.pause().stop().destroy()
        service.onDestroy()
    }
}
