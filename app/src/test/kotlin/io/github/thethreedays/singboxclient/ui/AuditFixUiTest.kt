package io.github.thethreedays.singboxclient.ui

import android.Manifest
import androidx.test.core.app.ApplicationProvider
import io.github.thethreedays.singboxclient.HangxianApp
import io.github.thethreedays.singboxclient.MemoryHangxianApp
import io.github.thethreedays.singboxclient.pumpMain
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = MemoryHangxianApp::class)
class AuditFixUiTest {
    @Test
    @Config(sdk = [34])
    fun notificationPermissionIsRequestedOnApi33Plus() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val requested = shadowOf(activity).lastRequestedPermission
        assertTrue(
            requested?.requestedPermissions?.contains(Manifest.permission.POST_NOTIFICATIONS) == true ||
                activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED,
        )
        activity.finish()
    }

    @Test
    @Config(sdk = [28])
    fun notificationPermissionRequestDoesNotCrashOnOlderApi() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertFalse(activity.isFinishing)
        activity.finish()
    }

    @Test
    @Config(sdk = [34])
    fun loadedGateKeepsActivityAliveUntilProfileLoad() {
        val app = ApplicationProvider.getApplicationContext<HangxianApp>()
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val deadline = System.currentTimeMillis() + 5_000
        while (!app.session.state.value.loaded && System.currentTimeMillis() < deadline) {
            pumpMain(20)
        }
        assertTrue(app.session.state.value.loaded)
        assertFalse(activity.isFinishing)
        activity.finish()
    }

    @Test
    @Config(sdk = [34])
    fun backDoesNotCrashMainActivity() {
        val app = ApplicationProvider.getApplicationContext<HangxianApp>()
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val deadline = System.currentTimeMillis() + 5_000
        while (!app.session.state.value.loaded && System.currentTimeMillis() < deadline) {
            pumpMain(20)
        }
        if (!app.session.state.value.onboarded) {
            app.session.completeOnboarding()
            val until = System.currentTimeMillis() + 4_000
            while (!app.session.state.value.onboarded && System.currentTimeMillis() < until) {
                pumpMain(20)
            }
        }
        pumpMain(80)
        activity.onBackPressedDispatcher.onBackPressed()
        pumpMain(50)
        assertFalse(activity.isDestroyed)
    }

    @Test
    @Config(sdk = [34])
    fun deniedNotificationPermissionShowsInAppNotice() {
        val app = ApplicationProvider.getApplicationContext<HangxianApp>()
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.onRequestPermissionsResult(
            71,
            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED),
        )
        val deadline = System.currentTimeMillis() + 4_000
        while (app.session.state.value.message?.contains("通知权限") != true && System.currentTimeMillis() < deadline) {
            pumpMain(20)
        }
        assertTrue(app.session.state.value.message?.contains("通知权限") == true)
        activity.finish()
    }
}
