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
import androidx.compose.runtime.mutableStateOf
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
    Traffic("流量"),
    More("更多"),
}

@Composable
fun MainScreen(session: SessionController) {
    val state by session.state.collectAsStateWithLifecycle()
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val tab = Tab.entries[tabIndex]
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        session.consumeMessage()
    }
    AppLock(enabled = state.appLock) {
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
                                    Tab.Traffic -> Icons.Filled.Info
                                    Tab.More -> Icons.Filled.Settings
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
        when {
            showSettings -> SettingsScreen(
                state = state,
                onFakeIp = session::setFakeIp,
                onDnsRace = session::setDnsRace,
                onInterval = session::setSubscriptionInterval,
                onAppLock = session::setAppLock,
                onBack = { showSettings = false },
                modifier = modifier,
            )
            tab == Tab.Home -> HomeScreen(state, session::connect, session::disconnect, modifier)
            tab == Tab.Subscriptions -> SecretGate(state.appLock) {
                SubscriptionScreen(state, session, modifier)
            }
            tab == Tab.Nodes -> NodeScreen(state, session::select, session::testLatency, modifier)
            tab == Tab.Traffic -> TrafficScreen(session, state.trafficAvailable, modifier)
            tab == Tab.More -> MoreScreen(state, session, onOpenSettings = { showSettings = true }, modifier = modifier)
        }
    }
    }
}
