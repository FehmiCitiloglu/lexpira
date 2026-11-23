package com.lexpira.feature.reader

import kotlin.math.abs

enum class NavJumpReason {
    EXPLICIT_JUMP,
    TOC,
    SEARCH,
    INTERNAL_LINK,
    BOOKMARK,
    SCRUBBER,
    GO_TO_PAGE,
    NON_ADJACENT_SCROLL,
}

data class NavHistoryEntry(
    val pageIndex: Int,
    val offsetFraction: Float = 0f,
    val reason: NavJumpReason = NavJumpReason.EXPLICIT_JUMP,
)

/**
 * Browser-style back/forward navigation history for PDF reading.
 *
 * Records origin positions before significant jumps (`|target - origin| >= 2` or any
 * explicit TOC/search/internal-link/bookmark jump), powering the floating
 * `"← Return to page X"` pill and `Alt+Left` / `Alt+Right` keyboard shortcuts.
 */
class NavigationHistoryStack(
    private val maxSize: Int = DEFAULT_MAX_SIZE,
) {
    private val backStack = ArrayDeque<NavHistoryEntry>()
    private val forwardStack = ArrayDeque<NavHistoryEntry>()

    val canGoBack: Boolean get() = backStack.isNotEmpty()
    val canGoForward: Boolean get() = forwardStack.isNotEmpty()
    val latestBackTarget: NavHistoryEntry? get() = backStack.lastOrNull()
    val backDepth: Int get() = backStack.size
    val forwardDepth: Int get() = forwardStack.size

    /**
     * Records a jump from `(fromPage, fromOffset)` to `toPage`.
     * Returns true when a new back-history entry was pushed.
     */
    fun recordJump(
        fromPage: Int,
        fromOffset: Float = 0f,
        toPage: Int,
        reason: NavJumpReason = NavJumpReason.EXPLICIT_JUMP,
        explicitJump: Boolean = true,
    ): Boolean {
        if (fromPage < 0 || toPage < 0) return false
        val pageDelta = abs(toPage - fromPage)
        if (!explicitJump && pageDelta < NON_ADJACENT_THRESHOLD) return false
        if (pageDelta == 0 && reason != NavJumpReason.INTERNAL_LINK) return false

        val clampedOffset = fromOffset.coerceIn(0f, 1f)
        val top = backStack.lastOrNull()
        if (top != null && top.pageIndex == fromPage && abs(top.offsetFraction - clampedOffset) < 0.05f) {
            forwardStack.clear()
            return true
        }

        if (backStack.size >= maxSize) {
            backStack.removeFirst()
        }
        backStack.addLast(NavHistoryEntry(fromPage, clampedOffset, reason))
        forwardStack.clear()
        return true
    }

    /** Pops the most recent back destination and records `(currentPage, currentOffset)` on the forward stack. */
    fun goBack(currentPage: Int, currentOffset: Float = 0f): NavHistoryEntry? {
        val target = backStack.removeLastOrNull() ?: return null
        if (currentPage >= 0) {
            if (forwardStack.size >= maxSize) forwardStack.removeFirst()
            forwardStack.addLast(NavHistoryEntry(currentPage, currentOffset.coerceIn(0f, 1f), target.reason))
        }
        return target
    }

    /** Pops the most recent forward destination and records `(currentPage, currentOffset)` on the back stack. */
    fun goForward(currentPage: Int, currentOffset: Float = 0f): NavHistoryEntry? {
        val target = forwardStack.removeLastOrNull() ?: return null
        if (currentPage >= 0) {
            if (backStack.size >= maxSize) backStack.removeFirst()
            backStack.addLast(NavHistoryEntry(currentPage, currentOffset.coerceIn(0f, 1f), target.reason))
        }
        return target
    }

    fun clear() {
        backStack.clear()
        forwardStack.clear()
    }

    companion object {
        const val DEFAULT_MAX_SIZE = 50
        const val NON_ADJACENT_THRESHOLD = 2
    }
}
