package com.lexpira.core.database.sync

import java.util.Locale

/**
 * Deterministic Hybrid Logical Clock (HLC, Kulkarni et al. 2014) for accountless multi-device
 * BYOS synchronization.
 *
 * Canonical wire format: `"%015d-%06d-%s"` (`wallMillis-logicalCounter-nodeId`).
 * Because [wallMillis] and [logical] are fixed-width zero-padded unsigned decimal integers,
 * SQLite `TEXT` comparisons (`ORDER BY hlcTimestamp`, `hlcTimestamp > :watermark`) match
 * [compareTo] identically.
 */
data class HlcTimestamp(
    val wallMillis: Long,
    val logical: Int,
    val nodeId: String,
) : Comparable<HlcTimestamp> {

    init {
        require(wallMillis >= 0L) { "HLC wallMillis must be non-negative: $wallMillis" }
        require(logical in 0..MAX_LOGICAL) { "HLC logical counter out of bounds: $logical" }
        require(nodeId.isNotBlank()) { "HLC nodeId must not be blank" }
    }

    fun encode(): String = String.format(
        Locale.ROOT,
        "%015d-%06d-%s",
        wallMillis.coerceAtMost(MAX_WALL_MILLIS),
        logical,
        sanitizeNodeId(nodeId),
    )

    override fun compareTo(other: HlcTimestamp): Int {
        val wallCmp = wallMillis.compareTo(other.wallMillis)
        if (wallCmp != 0) return wallCmp
        val logCmp = logical.compareTo(other.logical)
        if (logCmp != 0) return logCmp
        return sanitizeNodeId(nodeId).compareTo(sanitizeNodeId(other.nodeId))
    }

    override fun toString(): String = encode()

    companion object {
        const val MAX_LOGICAL: Int = 999_999
        const val MAX_WALL_MILLIS: Long = 999_999_999_999_999L
        /** Reject/clamp remote wall clocks more than 7 days ahead of physical time to prevent clock-poisoning. */
        const val DEFAULT_MAX_FUTURE_DRIFT_MS: Long = 7L * 24L * 60L * 60L * 1000L

        fun sanitizeNodeId(raw: String): String =
            raw.trim()
                .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                .take(48)
                .ifEmpty { "local" }

        fun parseOrNull(encoded: String?): HlcTimestamp? {
            if (encoded.isNullOrBlank()) return null
            val firstDash = encoded.indexOf('-')
            if (firstDash <= 0) return null
            val secondDash = encoded.indexOf('-', firstDash + 1)
            if (secondDash <= firstDash + 1 || secondDash >= encoded.length - 1) return null

            val wall = encoded.substring(0, firstDash).toLongOrNull() ?: return null
            val logical = encoded.substring(firstDash + 1, secondDash).toIntOrNull() ?: return null
            val node = encoded.substring(secondDash + 1).trim()
            if (wall < 0L || logical !in 0..MAX_LOGICAL || node.isEmpty()) return null
            return HlcTimestamp(wallMillis = wall, logical = logical, nodeId = sanitizeNodeId(node))
        }

        fun parse(encoded: String): HlcTimestamp =
            requireNotNull(parseOrNull(encoded)) { "Invalid HLC timestamp: '$encoded'" }
    }
}

/**
 * Thread-safe monotonic Hybrid Logical Clock instance scoped to a single local [nodeId].
 */
class HybridLogicalClock(
    nodeId: String,
    initialTimestamp: HlcTimestamp? = null,
    private val maxFutureDriftMs: Long = HlcTimestamp.DEFAULT_MAX_FUTURE_DRIFT_MS,
    private val physicalClockMillis: () -> Long = { System.currentTimeMillis() },
) {
    val localNodeId: String = HlcTimestamp.sanitizeNodeId(nodeId)

    private var lastWallMillis: Long = initialTimestamp?.wallMillis ?: 0L
    private var lastLogical: Int = initialTimestamp?.logical ?: 0

    @Synchronized
    fun seedFromLatestStored(storedHlc: String?) {
        val parsed = HlcTimestamp.parseOrNull(storedHlc) ?: return
        if (parsed.wallMillis > lastWallMillis ||
            (parsed.wallMillis == lastWallMillis && parsed.logical > lastLogical)
        ) {
            lastWallMillis = parsed.wallMillis
            lastLogical = parsed.logical
        }
    }

    /** Generates a strictly increasing local [HlcTimestamp]. */
    @Synchronized
    fun tick(nowMillis: Long = physicalClockMillis()): HlcTimestamp {
        val physical = nowMillis.coerceAtLeast(0L)
        if (physical > lastWallMillis) {
            lastWallMillis = physical
            lastLogical = 0
        } else {
            if (lastLogical < HlcTimestamp.MAX_LOGICAL) {
                lastLogical += 1
            } else {
                lastWallMillis += 1L
                lastLogical = 0
            }
        }
        return HlcTimestamp(lastWallMillis, lastLogical, localNodeId)
    }

    /** Advances the local clock upon observing a [remote] event timestamp. */
    @Synchronized
    fun receive(remote: HlcTimestamp, nowMillis: Long = physicalClockMillis()): HlcTimestamp {
        val physical = nowMillis.coerceAtLeast(0L)
        val maxAllowedRemoteWall = physical + maxFutureDriftMs.coerceAtLeast(0L)
        val effectiveRemoteWall = remote.wallMillis.coerceAtMost(maxAllowedRemoteWall)

        val nextWall = maxOf(lastWallMillis, physical, effectiveRemoteWall)
        val nextLogical = when {
            nextWall == lastWallMillis && nextWall == effectiveRemoteWall ->
                maxOf(lastLogical, remote.logical) + 1
            nextWall == lastWallMillis ->
                lastLogical + 1
            nextWall == effectiveRemoteWall ->
                remote.logical + 1
            else -> 0
        }
        if (nextLogical <= HlcTimestamp.MAX_LOGICAL) {
            lastWallMillis = nextWall
            lastLogical = nextLogical
        } else {
            lastWallMillis = nextWall + 1L
            lastLogical = 0
        }
        return HlcTimestamp(lastWallMillis, lastLogical, localNodeId)
    }

    @Synchronized
    fun currentSnapshot(): HlcTimestamp = HlcTimestamp(lastWallMillis, lastLogical, localNodeId)
}
