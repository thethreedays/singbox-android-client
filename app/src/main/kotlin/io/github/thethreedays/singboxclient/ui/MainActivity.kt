package io.github.thethreedays.singboxclient.ui

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import io.github.thethreedays.singboxclient.HangxianApp

class MainActivity : ComponentActivity() {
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
        setContent {
            HangxianTheme {
                LaunchedEffect(session) {
                    session.vpnPermission.collect { vpnPermission.launch(it) }
                }
                MainScreen(session)
            }
        }
    }
}
