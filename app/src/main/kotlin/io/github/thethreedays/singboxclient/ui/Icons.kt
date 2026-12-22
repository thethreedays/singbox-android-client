package io.github.thethreedays.singboxclient.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 底部五个入口和页面里的小图标都画在本地，不引入整包 material-icons-extended。
 * 线条用纯黑，显示时由 Icon 的 tint 上色。
 */
object HangxianIcons {
    val Home: ImageVector by lazy { icon { home() } }
    val Subscriptions: ImageVector by lazy { icon { subscriptions() } }
    val Nodes: ImageVector by lazy { icon { nodes() } }
    val Traffic: ImageVector by lazy { icon { traffic() } }
    val More: ImageVector by lazy { icon { more() } }
    val Back: ImageVector by lazy { icon { back() } }
    val Chevron: ImageVector by lazy { icon { chevron() } }
    val Search: ImageVector by lazy { icon { search() } }
    val Power: ImageVector by lazy { icon { power() } }
    val Shield: ImageVector by lazy { icon { shield() } }
    val Lock: ImageVector by lazy { icon { lock() } }
    val Info: ImageVector by lazy { icon { info() } }
    val Link: ImageVector by lazy { icon { link() } }
}

private fun icon(block: ImageVector.Builder.() -> Unit): ImageVector =
    ImageVector.Builder(
        name = "hangxian",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply(block).build()

private fun ImageVector.Builder.line(block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) {
    path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.7f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        pathBuilder = block,
    )
}

private fun ImageVector.Builder.home() {
    line {
        moveTo(4f, 11f)
        lineTo(12f, 4.2f)
        lineTo(20f, 11f)
        moveTo(6.2f, 9.8f)
        verticalLineTo(19.2f)
        horizontalLineTo(17.8f)
        verticalLineTo(9.8f)
        moveTo(10f, 19.2f)
        verticalLineTo(14f)
        horizontalLineTo(14f)
        verticalLineTo(19.2f)
    }
}

private fun ImageVector.Builder.subscriptions() {
    // 两张错开的卡片。圆弧在这个矢量路径里会画丢，所以只用直线。
    line {
        moveTo(8f, 4.4f)
        lineTo(19.2f, 4.4f)
        lineTo(19.2f, 15.2f)
        lineTo(16.4f, 15.2f)
        moveTo(4.8f, 7.6f)
        lineTo(16.2f, 7.6f)
        lineTo(16.2f, 19.6f)
        lineTo(4.8f, 19.6f)
        close()
        moveTo(7.2f, 11.4f)
        lineTo(13.6f, 11.4f)
        moveTo(7.2f, 14.8f)
        lineTo(12.2f, 14.8f)
    }
}

private fun ImageVector.Builder.nodes() {
    line {
        moveTo(10.2f, 6.4f)
        lineTo(19.4f, 6.4f)
        moveTo(10.2f, 12f)
        lineTo(19.4f, 12f)
        moveTo(10.2f, 17.6f)
        lineTo(19.4f, 17.6f)
    }
    box(4.2f, 4.6f)
    box(4.2f, 10.2f)
    box(4.2f, 15.8f)
}

private fun ImageVector.Builder.box(x: Float, y: Float) {
    path(fill = SolidColor(Color.Black)) {
        moveTo(x, y)
        lineTo(x + 4.4f, y)
        lineTo(x + 4.4f, y + 4.4f)
        lineTo(x, y + 4.4f)
        close()
    }
}

private fun ImageVector.Builder.traffic() {
    line {
        moveTo(8f, 19f)
        verticalLineTo(6.5f)
        moveTo(5.2f, 9.2f)
        lineTo(8f, 6f)
        lineTo(10.8f, 9.2f)
        moveTo(16f, 5f)
        verticalLineTo(17.5f)
        moveTo(13.2f, 14.8f)
        lineTo(16f, 18f)
        lineTo(18.8f, 14.8f)
    }
}

private fun ImageVector.Builder.more() {
    square(4.5f, 4.5f)
    square(13.2f, 4.5f)
    square(4.5f, 13.2f)
    square(13.2f, 13.2f)
}

private fun ImageVector.Builder.square(x: Float, y: Float) {
    path(fill = SolidColor(Color.Black)) {
        moveTo(x, y + 1.4f)
        arcTo(1.4f, 1.4f, 0f, false, true, x + 1.4f, y)
        horizontalLineTo(x + 5f)
        arcTo(1.4f, 1.4f, 0f, false, true, x + 6.4f, y + 1.4f)
        verticalLineTo(y + 5f)
        arcTo(1.4f, 1.4f, 0f, false, true, x + 5f, y + 6.4f)
        horizontalLineTo(x + 1.4f)
        arcTo(1.4f, 1.4f, 0f, false, true, x, y + 5f)
        close()
    }
}

private fun ImageVector.Builder.back() {
    line {
        moveTo(19f, 12f)
        horizontalLineTo(6f)
        moveTo(11f, 7f)
        lineTo(6f, 12f)
        lineTo(11f, 17f)
    }
}

private fun ImageVector.Builder.chevron() {
    line {
        moveTo(9f, 6f)
        lineTo(15f, 12f)
        lineTo(9f, 18f)
    }
}

private fun ImageVector.Builder.search() {
    line {
        moveTo(11f, 11f)
        moveTo(15.2f, 11f)
        arcTo(4.2f, 4.2f, 0f, true, true, 6.8f, 11f)
        arcTo(4.2f, 4.2f, 0f, true, true, 15.2f, 11f)
        moveTo(14.2f, 14.2f)
        lineTo(19f, 19f)
    }
}

private fun ImageVector.Builder.power() {
    line {
        moveTo(12f, 4.2f)
        verticalLineTo(11.2f)
        moveTo(7.4f, 7.2f)
        arcTo(6.4f, 6.4f, 0f, true, false, 16.6f, 7.2f)
    }
}

private fun ImageVector.Builder.shield() {
    line {
        moveTo(12f, 3.6f)
        lineTo(19f, 6.4f)
        verticalLineTo(11.6f)
        arcTo(7.2f, 8.4f, 0f, false, true, 12f, 20.4f)
        arcTo(7.2f, 8.4f, 0f, false, true, 5f, 11.6f)
        verticalLineTo(6.4f)
        close()
        moveTo(9.2f, 12.1f)
        lineTo(11.2f, 14.1f)
        lineTo(15.1f, 9.8f)
    }
}

private fun ImageVector.Builder.lock() {
    line {
        moveTo(8f, 11f)
        horizontalLineTo(16f)
        verticalLineTo(19.2f)
        horizontalLineTo(8f)
        close()
        moveTo(9.4f, 11f)
        verticalLineTo(8.2f)
        arcTo(2.6f, 2.6f, 0f, false, true, 14.6f, 8.2f)
        verticalLineTo(11f)
    }
}

private fun ImageVector.Builder.info() {
    line {
        moveTo(12f, 12f)
        moveTo(16.4f, 12f)
        arcTo(4.4f, 4.4f, 0f, true, true, 7.6f, 12f)
        arcTo(4.4f, 4.4f, 0f, true, true, 16.4f, 12f)
        moveTo(12f, 10.6f)
        verticalLineTo(15.4f)
        moveTo(12f, 8.4f)
        verticalLineTo(8.6f)
    }
}

private fun ImageVector.Builder.link() {
    line {
        moveTo(9.4f, 14.6f)
        lineTo(14.6f, 9.4f)
        moveTo(8.2f, 12.2f)
        lineTo(6.6f, 13.8f)
        arcTo(3.1f, 3.1f, 0f, false, false, 11f, 18.2f)
        lineTo(12.6f, 16.6f)
        moveTo(15.8f, 11.8f)
        lineTo(17.4f, 10.2f)
        arcTo(3.1f, 3.1f, 0f, false, false, 13f, 5.8f)
        lineTo(11.4f, 7.4f)
    }
}
