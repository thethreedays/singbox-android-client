package io.github.thethreedays.singboxclient.subscription

import java.security.MessageDigest

/**
 * 单次解析里复用一个 MessageDigest。
 * getInstance 会查 Provider，每个节点都调用的话，上千节点会多出同样数量的短生命对象。
 * reset 之后继续 update，时间仍是 O(字段长度)，额外空间 O(1)。
 * 实例不是线程安全的，一次解析专用一个工厂。
 */
internal class NodeFactory(
    private val digest: MessageDigest = MessageDigest.getInstance("SHA-256"),
) {
    fun create(
        name: String,
        protocol: String,
        server: String,
        port: Int,
        secret: String,
        method: String? = null,
        network: String? = null,
        path: String? = null,
        host: String? = null,
        sni: String? = null,
        alpn: String? = null,
        flow: String? = null,
        congestion: String? = null,
        tls: Boolean = false,
        insecureRequested: Boolean = false,
        realityPublicKey: String? = null,
        realityShortId: String? = null,
        clientFingerprint: String? = null,
        localAddress: String? = null,
        peerPublicKey: String? = null,
        preSharedKey: String? = null,
        hopPorts: String? = null,
        alterId: Int = 0,
        obfs: String? = null,
        obfsPassword: String? = null,
        maxEarlyData: Int? = null,
        earlyDataHeaderName: String? = null,
        echEnabled: Boolean = false,
        echQueryServerName: String? = null,
        tlsFragment: Boolean = false,
    ): ProxyNode? {
        if (protocol !in Protocols.PROXY) return null
        // 1.14 没有 xhttp。放进节点列表只会在连接时失败，导入时就拒绝。
        if (Transports.rejected(network)) return null
        val normalizedServer = normalizeServer(server) ?: return null
        if (port !in 1..65535) return null
        if (secret.isBlank()) return null
        val safeAlterId = alterId.coerceAtLeast(0)
        // 新字段为空时不参与哈希，这样旧节点的 id 不变，延迟记录还能对上。
        val extra = buildList {
            add(realityPublicKey)
            add(realityShortId)
            add(clientFingerprint)
            add(localAddress)
            add(peerPublicKey)
            add(preSharedKey)
            add(hopPorts)
            // 混淆为空时不进哈希，旧节点的 id 和延迟记录保持不变。
            if (!obfs.isNullOrBlank() || !obfsPassword.isNullOrBlank()) {
                add(obfs)
                add(obfsPassword)
            }
            if (maxEarlyData != null && maxEarlyData > 0) add("ed=$maxEarlyData")
            if (echEnabled) add("ech=${echQueryServerName.orEmpty()}")
            if (tlsFragment) add("frag=1")
        }
        val id = if (extra.all { it.isNullOrBlank() } && safeAlterId == 0) {
            fingerprint(protocol, normalizedServer, port, secret, method, network, path, host, sni, alpn, flow, congestion, tls)
        } else if (safeAlterId == 0) {
            fingerprint(protocol, normalizedServer, port, secret, method, network, path, host, sni, alpn, flow, congestion, tls, *extra.toTypedArray())
        } else {
            fingerprint(protocol, normalizedServer, port, secret, method, network, path, host, sni, alpn, flow, congestion, tls, *extra.toTypedArray(), safeAlterId)
        }
        val display = name.trim().ifBlank { "$protocol $normalizedServer $port" }
        return ProxyNode(
            id = id,
            name = display,
            protocol = protocol,
            server = normalizedServer,
            port = port,
            secret = secret,
            method = method.blankToNull(),
            network = network.blankToNull(),
            path = path.blankToNull(),
            host = host.blankToNull(),
            sni = sni.blankToNull(),
            alpn = alpn.blankToNull(),
            flow = flow.blankToNull(),
            congestion = congestion.blankToNull(),
            tls = tls,
            insecureRequested = insecureRequested,
            realityPublicKey = realityPublicKey.blankToNull(),
            realityShortId = realityShortId.blankToNull(),
            clientFingerprint = clientFingerprint.blankToNull(),
            localAddress = localAddress.blankToNull(),
            peerPublicKey = peerPublicKey.blankToNull(),
            preSharedKey = preSharedKey.blankToNull(),
            hopPorts = HopPorts.normalize(hopPorts),
            alterId = safeAlterId,
            obfs = obfs.blankToNull(),
            obfsPassword = obfsPassword.blankToNull(),
            maxEarlyData = maxEarlyData?.takeIf { it > 0 }?.coerceAtMost(4096),
            earlyDataHeaderName = earlyDataHeaderName.blankToNull(),
            echEnabled = echEnabled,
            echQueryServerName = echQueryServerName.blankToNull(),
            tlsFragment = tlsFragment,
        )
    }

    private fun fingerprint(vararg parts: Any?): String {
        digest.reset()
        for (part in parts) {
            digest.update(part?.toString().orEmpty().toByteArray(Charsets.UTF_8))
            digest.update(0)
        }
        return digest.digest().toHex()
    }
}

internal fun normalizeServer(server: String): String? {
    val trimmed = server.trim()
    if (trimmed.isEmpty()) return null
    // 域名大小写不敏感。IPv6 保留原样，避免把压缩形式和大小写搅在一起之后对不上。
    return if (trimmed.contains(':')) trimmed else trimmed.lowercase()
}

private fun String?.blankToNull(): String? = this?.trim()?.ifBlank { null }

internal fun ByteArray.toHex(): String {
    val alphabet = "0123456789abcdef"
    val out = CharArray(size * 2)
    for (index in indices) {
        val value = this[index].toInt() and 0xff
        out[index * 2] = alphabet[value ushr 4]
        out[index * 2 + 1] = alphabet[value and 0x0f]
    }
    return String(out)
}
