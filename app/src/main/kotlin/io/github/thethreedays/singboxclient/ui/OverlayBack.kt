package io.github.thethreedays.singboxclient.ui

/**
 * 系统返回先关掉最上面的覆盖层。
 * 节点编辑盖在设置上面，所以编辑页要先关。
 */
internal object OverlayBack {
    fun closeMain(showSettings: Boolean, editingNode: String?): Pair<Boolean, String?> {
        if (editingNode != null) return showSettings to null
        if (showSettings) return false to null
        return showSettings to editingNode
    }

    /** 节点、订阅和首页打开的覆盖层关掉后，回到打开它的那一页。 */
    fun closeTabOverlay(overlay: String?): String? = if (overlay.isNullOrBlank()) overlay else null

    /** 设置里的子页先回到设置首页，再按一次才关掉设置。 */
    fun closeSettings(page: String): String? = when (page) {
        "settings" -> null
        "advanced", "diagnostics" -> "settings"
        "rules", "security", "chain", "speed" -> "advanced"
        else -> null
    }

    fun closeMore(page: String): String = if (page != "menu") "menu" else page
}
