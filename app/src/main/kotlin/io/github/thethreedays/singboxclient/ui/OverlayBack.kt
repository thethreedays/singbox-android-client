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

    fun closeMore(page: String): String = if (page != "menu") "menu" else page
}
