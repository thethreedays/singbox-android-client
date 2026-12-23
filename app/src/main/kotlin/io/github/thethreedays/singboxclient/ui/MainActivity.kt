package io.github.thethreedays.singboxclient.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.thethreedays.singboxclient.HangxianApp

/**
 * 用 FragmentActivity 是因为生物识别对话框要挂在它上面。
 * Compose 的 setContent 只认 ComponentActivity，所以这里自己放一个 ComposeView，并接上生命周期。
 */
class MainActivity : FragmentActivity() {
    private val session get() = (application as HangxianApp).session

    // 必须在 STARTED 之前注册。放进 onCreate 里再立刻 launch，FragmentActivity 会拿到超出 16 位的 requestCode 并崩掉。
    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            session.onVpnPermissionGranted()
        } else {
            session.onVpnPermissionDenied()
        }
    }
    private var askedNotifications = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) deliverShare(session, intent)
        val composeView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@MainActivity)
            setViewTreeSavedStateRegistryOwner(this@MainActivity)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setContent {
                val state by session.state.collectAsStateWithLifecycle()
                HangxianTheme(state.theme) {
                    CompositionLocalProvider(LocalLang provides resolveLang(state.language)) {
                        androidx.compose.runtime.LaunchedEffect(session) {
                            session.vpnPermission.collect { vpnPermission.launch(it) }
                        }
                        androidx.compose.runtime.LaunchedEffect(session) {
                            session.notificationPermission.collect { askNotifications() }
                        }
                        MainScreen(session)
                    }
                }
            }
        }
        setContentView(composeView)
    }

    override fun onStart() {
        super.onStart()
        // API 33 以下没有运行时通知权限。申请放在 onStart，避免 onCreate 期间 launch。
        // 默认打开通知。用户关掉之后，启动时不再反复弹权限框。
        if (!askedNotifications && session.state.value.notificationsEnabled) {
            askedNotifications = true
            askNotifications()
        }
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT < 33) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        // FragmentActivity 要求 requestCode 落在低 16 位。Activity Result API 生成的码会超出，申请通知权限会直接崩。
        ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_REQUEST)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == NOTIFICATION_REQUEST && grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
            session.noteNotificationsDenied()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if ((application as HangxianApp).sessionReady()) {
            deliverShare((application as HangxianApp).session, intent)
        }
    }

    private fun deliverShare(session: io.github.thethreedays.singboxclient.session.SessionController, intent: Intent?) {
        if (intent == null) return
        val text = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }
        if (text != null) session.importShared(text)
    }

    private companion object {
        const val NOTIFICATION_REQUEST = 71
    }
}
