package io.github.thethreedays.singboxclient.ui

import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val session = (application as HangxianApp).session
        val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                session.onVpnPermissionGranted()
            } else {
                session.onVpnPermissionDenied()
            }
        }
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
                        MainScreen(session)
                    }
                }
            }
        }
        setContentView(composeView)
    }
}
