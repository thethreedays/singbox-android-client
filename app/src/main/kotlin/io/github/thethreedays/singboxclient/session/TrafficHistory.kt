package io.github.thethreedays.singboxclient.session

import io.github.thethreedays.singboxclient.core.TrafficLedger
import io.github.thethreedays.singboxclient.storage.BlobNames
import io.github.thethreedays.singboxclient.storage.SecureBlobStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 流量只留在本机加密文件里。按天合并，不按连接存目的地址，所以文件里没有访问目标。
 * 备份不包含这份文件。
 */
class TrafficHistory(
    private val store: SecureBlobStore,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private var days = emptyMap<Long, Map<String, TrafficLedger.Counter>>()
    private var loaded = false
    private var lastWriteMs = 0L
    private val summaries = MutableStateFlow<List<Pair<Long, Map<String, TrafficLedger.Counter>>>>(emptyList())
    val recent: StateFlow<List<Pair<Long, Map<String, TrafficLedger.Counter>>>> = summaries

    suspend fun warm() = mutex.withLock { load() }

    suspend fun record(delta: Map<String, TrafficLedger.Counter>) = mutex.withLock {
        load()
        val day = System.currentTimeMillis() / 86_400_000L
        days = TrafficLedger.add(days, day, delta)
        summaries.value = days.entries.sortedByDescending { it.key }.take(7).map { it.key to it.value }
        val now = System.currentTimeMillis()
        // 加密写盘是贵的。内存里的累计马上可见，磁盘最多 15 秒一次。
        if (now - lastWriteMs < 15_000) return
        lastWriteMs = now
        val rows = days.flatMap { (bucket, nodes) ->
            nodes.map { (node, amount) -> TrafficRow(bucket, node, amount.up, amount.down) }
        }
        val encoded = json.encodeToString(TrafficFile.serializer(), TrafficFile(rows)).toByteArray()
        withContext(Dispatchers.IO) { store.write(BlobNames.TRAFFIC, encoded) }
    }

    private suspend fun load() {
        if (loaded) return
        loaded = true
        val bytes = withContext(Dispatchers.IO) { store.read(BlobNames.TRAFFIC) } ?: return
        val file = runCatching {
            json.decodeFromString(TrafficFile.serializer(), bytes.toString(Charsets.UTF_8))
        }.getOrNull() ?: return
        val map = LinkedHashMap<Long, Map<String, TrafficLedger.Counter>>()
        for (row in file.rows) {
            val day = LinkedHashMap(map[row.day].orEmpty())
            day[row.nodeId] = TrafficLedger.Counter(row.up, row.down)
            map[row.day] = day
        }
        days = map
        summaries.value = days.entries.sortedByDescending { it.key }.take(7).map { it.key to it.value }
    }
}

@Serializable
private data class TrafficFile(val rows: List<TrafficRow> = emptyList())

@Serializable
private data class TrafficRow(val day: Long, val nodeId: String, val up: Long, val down: Long)

object MaintenanceClock {
    private const val PREFS = "hangxian-ui"
    private const val KEY = "last-maintenance"

    fun read(context: android.content.Context): Long =
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getLong(KEY, 0)

    fun mark(context: android.content.Context) {
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY, System.currentTimeMillis())
            .apply()
    }
}
