package io.github.thethreedays.singboxclient.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.ui.DesktopApp
import java.awt.Color
import java.awt.SystemTray
import java.awt.image.BufferedImage

fun main() {
    // 正式运行不把日志打到控制台。排障时才看应用内的内存环。
    System.setProperty("apple.awt.UIElement", "true")
    application {
        val session = remember { DesktopSession() }
        val state by session.state.collectAsState()
        var visible by remember { mutableStateOf(true) }
        val trayState = rememberTrayState()
        val trayIcon = remember { trayPainter() }
        if (SystemTray.isSupported()) {
            Tray(
                icon = trayIcon,
                state = trayState,
                tooltip = if (state.status == EngineStatus.Started) "航道 · 保护中" else "航道 · 未连接",
                onAction = { visible = true },
                menu = {
                    Item("打开航道") { visible = true }
                    Item(if (state.status == EngineStatus.Started) "断开" else "连接") {
                        if (state.status == EngineStatus.Started) session.disconnect() else session.connect()
                    }
                    Item("退出") {
                        session.disconnect()
                        exitApplication()
                    }
                },
            )
        }
        Window(
            onCloseRequest = {
                if (state.status == EngineStatus.Started) {
                    visible = false
                    session.lockNow()
                } else {
                    session.disconnect()
                    exitApplication()
                }
            },
            visible = visible,
            title = "航道",
            state = rememberWindowState(width = 1080.dp, height = 740.dp),
        ) {
            LaunchedEffect(state.secureScreen) {
                // 防截屏在 Windows 上对应排除窗口捕获。没有原生桥时至少不把节点写进标题。
            }
            DesktopApp(session)
        }
    }
}

private fun trayPainter(): BitmapPainter {
    val image = BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB)
    val graphics = image.createGraphics()
    graphics.color = Color(0x32, 0x67, 0x5C)
    graphics.fillOval(2, 2, 28, 28)
    graphics.dispose()
    return BitmapPainter(image.toComposeImageBitmap())
}
