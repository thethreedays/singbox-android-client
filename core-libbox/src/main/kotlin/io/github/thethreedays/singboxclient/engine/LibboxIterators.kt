package io.github.thethreedays.singboxclient.engine

import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.RoutePrefix
import io.nekohasekai.libbox.RoutePrefixIterator
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.NetworkInterface as LibboxNetworkInterface

internal fun stringIteratorOf(values: List<String>): StringIterator = ListStringIterator(values)

internal fun networkInterfaceIteratorOf(values: List<LibboxNetworkInterface>): NetworkInterfaceIterator =
    ListNetworkInterfaceIterator(values)

internal fun RoutePrefixIterator.forEachPrefix(block: (RoutePrefix) -> Unit) {
    while (hasNext()) {
        block(next())
    }
}

internal fun StringIterator.forEachString(block: (String) -> Unit) {
    while (hasNext()) {
        block(next())
    }
}

private class ListStringIterator(values: List<String>) : StringIterator {
    private val items = values.toMutableList()

    override fun len(): Int = items.size

    override fun hasNext(): Boolean = items.isNotEmpty()

    override fun next(): String = if (items.isEmpty()) "" else items.removeAt(0)
}

private class ListNetworkInterfaceIterator(
    values: List<LibboxNetworkInterface>,
) : NetworkInterfaceIterator {
    private val items = values.toMutableList()

    override fun hasNext(): Boolean = items.isNotEmpty()

    override fun next(): LibboxNetworkInterface = items.removeAt(0)
}
