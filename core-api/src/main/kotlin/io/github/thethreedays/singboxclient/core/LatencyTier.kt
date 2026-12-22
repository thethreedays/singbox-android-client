package io.github.thethreedays.singboxclient.core

/** 延迟分档。超时和失败没有毫秒数，一律算红。 */
enum class LatencyTier { Good, Fair, Bad, Unknown }

object LatencyScale {
    fun tier(ms: Double?, timedOut: Boolean): LatencyTier = when {
        timedOut -> LatencyTier.Bad
        ms == null -> LatencyTier.Unknown
        ms < 150.0 -> LatencyTier.Good
        ms <= 400.0 -> LatencyTier.Fair
        else -> LatencyTier.Bad
    }
}
