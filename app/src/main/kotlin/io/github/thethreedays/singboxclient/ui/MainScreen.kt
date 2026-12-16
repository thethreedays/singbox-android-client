package io.github.thethreedays.singboxclient.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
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
import androidx.compose.ui.unit.dp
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
    var editingNode by rememberSaveable { mutableStateOf<String?>(null) }
    val tab = Tab.entries[tabIndex]
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        session.consumeMessage()
    }
    AppLock(enabled = state.appLock, onDuress = session::submitDuress) {
    ProtectWindow(state.secureScreen)
    if (!state.onboarded) {
        OnboardingScreen(session)
        return@AppLock
    }
    BoxWithConstraints {
    val wide = maxWidth >= 600.dp
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (!wide) TabBar(tabIndex) { tabIndex = it }
        },
    ) { padding ->
        Row(Modifier.padding(padding).fillMaxSize()) {
        if (wide) TabRail(tabIndex) { tabIndex = it }
        val modifier = Modifier.weight(1f)
        when {
            editingNode != null -> NodeEditor(session, editingNode, modifier) { editingNode = null }
            showSettings -> SettingsScreen(
                state = state,
                onFakeIp = session::setFakeIp,
                onDnsRace = session::setDnsRace,
                onInterval = session::setSubscriptionInterval,
                onAppLock = session::setAppLock,
                onSecure = session::setSecureScreen,
                onTheme = session::setTheme,
                onLanguage = session::setLanguage,
                onPower = session::setPowerSaver,
                onTls = session::setTls,
                onBack = { showSettings = false },
                modifier = modifier,
            )
            tab == Tab.Home -> HomeScreen(state, session::connect, session::disconnect, modifier)
            tab == Tab.Subscriptions -> SecretGate(state.appLock) {
                SubscriptionScreen(state, session, modifier)
            }
            tab == Tab.Nodes -> NodeScreen(state, session::select, session::testLatency, onEdit = { editingNode = it }, onFavorite = session::toggleFavorite, modifier = modifier)
            tab == Tab.Traffic -> TrafficScreen(session, state, modifier)
            tab == Tab.More -> MoreScreen(state, session, onOpenSettings = { showSettings = true }, modifier = modifier)
        }
        }
    }
    }
    }
}

@Composable
private fun tabLabel(tab: Tab): String = when (tab) {
    Tab.Home -> tx("首页", "Home")
    Tab.Subscriptions -> tx("订阅", "Subs")
    Tab.Nodes -> tx("节点", "Nodes")
    Tab.Traffic -> tx("流量", "Traffic")
    Tab.More -> tx("更多", "More")
}

@Composable
internal fun TabBar(selected: Int, onSelect: (Int) -> Unit) {
    Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        NavigationBar(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ) {
            Tab.entries.forEachIndexed { index, item ->
                NavigationBarItem(
                    selected = selected == index,
                    onClick = { onSelect(index) },
                    icon = { Icon(tabIcon(item), contentDescription = tabLabel(item)) },
                    label = { Text(tabLabel(item)) },
                    colors = navColors(),
                )
            }
        }
    }
}

@Composable
internal fun TabRail(selected: Int, onSelect: (Int) -> Unit) {
    NavigationRail(
        modifier = Modifier.width(88.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Tab.entries.forEachIndexed { index, item ->
            NavigationRailItem(
                selected = selected == index,
                onClick = { onSelect(index) },
                icon = { Icon(tabIcon(item), contentDescription = tabLabel(item)) },
                label = { Text(tabLabel(item)) },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                ),
            )
        }
    }
}

@Composable
private fun navColors() = NavigationBarItemDefaults.colors(
    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
    selectedTextColor = MaterialTheme.colorScheme.primary,
    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
)

@Composable
private fun tabIcon(tab: Tab) = when (tab) {
    Tab.Home -> HangxianIcons.Home
    Tab.Subscriptions -> HangxianIcons.Subscriptions
    Tab.Nodes -> HangxianIcons.Nodes
    Tab.Traffic -> HangxianIcons.Traffic
    Tab.More -> HangxianIcons.More
}
