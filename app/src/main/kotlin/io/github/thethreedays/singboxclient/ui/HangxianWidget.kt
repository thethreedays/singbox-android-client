package io.github.thethreedays.singboxclient.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.Text
import io.github.thethreedays.singboxclient.session.TunnelSignals

/**
 * 桌面小组件。updatePeriodMillis 为 0，只在连接状态变化时由应用推送。
 * 文案固定为「航道 / 保护中 / 未连接」，锁屏上也不会出现服务器。
 */
class HangxianWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val connected = TunnelSignals.read(context)
        val lang = resolveLang(tileLanguage(context))
        provideContent {
            GlanceTheme {
                WidgetBody(connected, lang)
            }
        }
    }
}

@Composable
private fun WidgetBody(connected: Boolean, lang: String) {
    Column(
        modifier = GlanceModifier.fillMaxSize().padding(12.dp).clickable(androidx.glance.appwidget.action.actionRunCallback<ToggleTunnel>()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.Start,
    ) {
        Text(UiText.display(lang, "航道"))
        Spacer(GlanceModifier.height(4.dp))
        Text(UiText.display(lang, if (connected) "保护中" else "未连接"))
        Spacer(GlanceModifier.height(4.dp))
        Text(UiText.display(lang, if (connected) "点按断开" else "点按连接"))
    }
}

class ToggleTunnel : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        TunnelSignals.toggle(context)
    }
}

class HangxianWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HangxianWidget()
}
