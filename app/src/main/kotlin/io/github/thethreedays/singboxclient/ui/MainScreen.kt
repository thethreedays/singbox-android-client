package io.github.thethreedays.singboxclient.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.activity.compose.BackHandler
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
    var settingsPage by rememberSaveable { mutableStateOf<String?>(null) }
    var tileHint by rememberSaveable { mutableStateOf(false) }
    var editingNode by rememberSaveable { mutableStateOf<String?>(null) }
    val showSettings = settingsPage != null
    val tab = Tab.entries[tabIndex]
    val context = androidx.compose.ui.platform.LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(UiText.display(resolveLang(state.language), message))
        session.consumeMessage()
    }
    if (!state.loaded) {
        // 配置还没读完时，应用锁和引导标记都还是默认值。先停在空白页，避免闪出错误的界面。
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        return
    }
    AppLock(enabled = state.appLock, onDuress = session::submitDuress) {
    ProtectWindow(state.secureScreen)
    if (!state.onboarded) {
        OnboardingScreen(session)
        return@AppLock
    }
    BackHandler(enabled = showSettings || editingNode != null) {
        if (editingNode != null) {
            editingNode = null
        } else {
            settingsPage = OverlayBack.closeSettings(settingsPage ?: "settings")
        }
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
            settingsPage == "advanced" -> AdvancedSettingsScreen(
                state = state,
                onFakeIp = session::setFakeIp,
                onDnsRace = session::setDnsRace,
                onSplitDns = session::setSplitDns,
                onTls = session::setTls,
                onWebBlock = session::setWebContentBlocking,
                onShareLan = session::setShareLan,
                onFetchMode = session::setSubscriptionFetchMode,
                onUserAgent = session::setSubscriptionUserAgent,
                onUrlTestUrl = session::setUrlTestUrl,
                onDnsUpstream = session::setDnsUpstream,
                onOpenRules = { settingsPage = "rules" },
                onOpenSecurity = { settingsPage = "security" },
                onOpenChain = { settingsPage = "chain" },
                onOpenPerformance = { settingsPage = "speed" },
                onBack = { settingsPage = "settings" },
                modifier = modifier,
            )
            settingsPage == "diagnostics" -> DiagnosticsScreen(state, session, onBack = { settingsPage = "settings" }, modifier = modifier)
            settingsPage == "rules" -> RuleSetScreen(state, session, modifier) { settingsPage = "advanced" }
            settingsPage == "security" -> SecurityScreen(session, state, modifier) { settingsPage = "advanced" }
            settingsPage == "chain" -> ChainScreen(state, session, modifier) { settingsPage = "advanced" }
            settingsPage == "speed" -> PerformanceScreen(session, state, modifier) { settingsPage = "advanced" }
            showSettings -> SettingsScreen(
                state = state,
                onInterval = session::setSubscriptionInterval,
                onAppLock = session::setAppLock,
                onSecure = session::setSecureScreen,
                onTheme = session::setTheme,
                onLanguage = session::setLanguage,
                onPower = session::setPowerSaver,
                onNotifications = session::setNotificationsEnabled,
                onRequestNotifications = session::requestNotificationPermission,
                onAddTile = {
                    tileHint = !TileAdd.request(context)
                },
                tileHint = tileHint,
                onOpenAdvanced = { settingsPage = "advanced" },
                onOpenDiagnostics = { settingsPage = "diagnostics" },
                onBack = { settingsPage = null },
                modifier = modifier,
            )
            tab == Tab.Home -> HomeScreen(state, session::connect, session::disconnect, session::select, session::setGlobalMode, modifier)
            tab == Tab.Subscriptions -> SecretGate(state.appLock) {
                SubscriptionScreen(state, session, modifier)
            }
            tab == Tab.Nodes -> NodeScreen(
                state,
                session::select,
                session::testLatency,
                onEdit = { editingNode = it },
                onFavorite = session::toggleFavorite,
                onPin = session::togglePin,
                onDedupe = session::dedupeNodes,
                onPaste = session::importClipboard,
                onStrategy = session::activateStrategy,
                modifier = modifier,
            )
            tab == Tab.Traffic -> TrafficScreen(session, state, modifier)
            tab == Tab.More -> MoreScreen(
                state,
                session,
                onOpenSettings = { settingsPage = "settings" },
                onOpenDiagnostics = { settingsPage = "diagnostics" },
                modifier = modifier,
            )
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
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            Tab.entries.forEachIndexed { index, item ->
                TabItem(item, selected == index) { onSelect(index) }
            }
        }
    }
}

@Composable
internal fun TabRail(selected: Int, onSelect: (Int) -> Unit) {
    Column(
        modifier = Modifier
            .width(88.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Tab.entries.forEachIndexed { index, item ->
            TabItem(item, selected == index) { onSelect(index) }
        }
    }
}

@Composable
private fun TabItem(tab: Tab, selected: Boolean, onClick: () -> Unit) {
    val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(tabIcon(tab), contentDescription = tabLabel(tab), tint = tint, modifier = Modifier.size(22.dp))
        }
        Text(tabLabel(tab), style = MaterialTheme.typography.labelSmall, color = tint)
    }
}

@Composable
private fun tabIcon(tab: Tab) = when (tab) {
    Tab.Home -> HangxianIcons.Home
    Tab.Subscriptions -> HangxianIcons.Subscriptions
    Tab.Nodes -> HangxianIcons.Nodes
    Tab.Traffic -> HangxianIcons.Traffic
    Tab.More -> HangxianIcons.More
}
