package io.github.thethreedays.singboxclient.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.thethreedays.singboxclient.session.SessionController

private enum class Tab(val label: String) {
    Home("首页"),
    Subscriptions("订阅"),
    Nodes("节点"),
    Settings("设置"),
}

@Composable
fun MainScreen(session: SessionController) {
    val state by session.state.collectAsStateWithLifecycle()
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val tab = Tab.entries[tabIndex]
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        session.consumeMessage()
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEachIndexed { index, item ->
                    NavigationBarItem(
                        selected = tabIndex == index,
                        onClick = { tabIndex = index },
                        icon = {
                            Icon(
                                imageVector = when (item) {
                                    Tab.Home -> Icons.Filled.Home
                                    Tab.Subscriptions -> Icons.Filled.Info
                                    Tab.Nodes -> Icons.Filled.Check
                                    Tab.Settings -> Icons.Filled.Settings
                                },
                                contentDescription = item.label,
                            )
                        },
                        label = { Text(item.label) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (tab) {
            Tab.Home -> HomeScreen(state, session::connect, session::disconnect, modifier)
            Tab.Subscriptions -> SubscriptionScreen(state, session, modifier)
            Tab.Nodes -> NodeScreen(state, session::select, session::testLatency, modifier)
            Tab.Settings -> SettingsScreen(
                state = state,
                onFakeIp = session::setFakeIp,
                onDnsRace = session::setDnsRace,
                modifier = modifier,
            )
        }
    }
}
