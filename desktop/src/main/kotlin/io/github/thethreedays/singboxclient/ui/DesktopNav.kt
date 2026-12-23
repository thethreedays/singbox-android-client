package io.github.thethreedays.singboxclient.ui

/**
 * 桌面子页用栈记来路。返回只弹出一层，避免写死回到设置或高级页。
 */
internal object DesktopNav {
    fun current(backStack: List<String>): String? = backStack.lastOrNull()

    fun open(backStack: MutableList<String>, route: String) {
        if (route.isBlank()) return
        backStack.add(route)
    }

    fun back(backStack: MutableList<String>) {
        if (backStack.isNotEmpty()) backStack.removeAt(backStack.lastIndex)
    }

    fun selectTab(backStack: MutableList<String>) {
        backStack.clear()
    }
}
