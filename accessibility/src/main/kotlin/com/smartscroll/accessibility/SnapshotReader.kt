package com.smartscroll.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.smartscroll.platform.Bounds
import com.smartscroll.platform.ScreenSnapshot
import com.smartscroll.platform.UiNode

/** Copies the visible part of an accessibility tree, bounded in size so a huge tree cannot stall us. */
internal class SnapshotReader {
    /** Live nodes matching the indices of the last snapshot. */
    private var live: List<AccessibilityNodeInfo> = emptyList()

    fun nodeAt(index: Int): AccessibilityNodeInfo? = live.getOrNull(index)

    fun clear() {
        live = emptyList()
    }

    fun read(root: AccessibilityNodeInfo, screenWidth: Int, screenHeight: Int): ScreenSnapshot {
        val nodes = ArrayList<UiNode>(200)
        val refs = ArrayList<AccessibilityNodeInfo>(200)
        val queue = ArrayDeque<Triple<AccessibilityNodeInfo, Int, Int>>()
        val rect = Rect()
        queue += Triple(root, 0, -1)
        while (queue.isNotEmpty() && nodes.size < MAX_NODES) {
            val (node, depth, parent) = queue.removeFirst()
            // A faded-out playback bar still knows the position; neighbours' bars are off screen and dropped later.
            val isBar = node.className?.endsWith("SeekBar") == true
            if (depth > 0 && !node.isVisibleToUser && !isBar) continue
            // Playback position and pager end can change without an event that invalidates Android's node cache.
            if (node.rangeInfo != null || node.isScrollable || isBar) node.refresh()
            node.getBoundsInScreen(rect)
            val index = nodes.size
            nodes += convert(node, index, rect).copy(parent = parent, childCount = node.childCount)
            refs += node
            if (depth >= MAX_DEPTH) continue
            for (i in 0 until node.childCount) {
                // Children can disappear between the count and the call.
                node.getChild(i)?.let { queue += Triple(it, depth + 1, index) }
            }
        }
        live = refs
        return ScreenSnapshot(root.packageName?.toString().orEmpty(), screenWidth, screenHeight, nodes)
    }

    private fun convert(n: AccessibilityNodeInfo, index: Int, r: Rect): UiNode {
        val actions = n.actionList
        val range = n.rangeInfo
        val collection = n.collectionInfo
        val span = range?.let { it.max - it.min } ?: 0f
        // What the user types is never read; the node only tells us to stop scrolling.
        val isPrivate = n.isPassword || n.isEditable
        return UiNode(
            index = index,
            bounds = Bounds(r.left, r.top, r.right, r.bottom),
            className = n.className?.toString().orEmpty(),
            viewId = n.viewIdResourceName?.substringAfterLast('/').orEmpty(),
            text = if (isPrivate) "" else n.text?.take(MAX_TEXT)?.toString().orEmpty(),
            description = if (isPrivate) "" else n.contentDescription?.take(MAX_TEXT)?.toString().orEmpty(),
            clickable = n.isClickable,
            scrollable = n.isScrollable,
            editable = isPrivate,
            focused = n.isFocused,
            canScrollForward = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD in actions,
            canScrollBackward = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD in actions,
            rowCount = collection?.rowCount ?: -1,
            columnCount = collection?.columnCount ?: -1,
            progress = if (range != null && span > 0f) ((range.current - range.min) / span).coerceIn(0f, 1f) else null,
        )
    }

    private companion object {
        const val MAX_NODES = 600
        const val MAX_DEPTH = 45
        const val MAX_TEXT = 200
    }
}

/** Layout structure only: every text is replaced by its length. */
internal fun ScreenSnapshot.toLayoutReport(): String = buildString {
    appendLine("$packageName ${width}x$height nodes=${nodes.size}")
    for (n in nodes) {
        val b = n.bounds
        append("${n.className.substringAfterLast('.')} id=${n.viewId.ifEmpty { "-" }} [${b.left},${b.top},${b.right},${b.bottom}]")
        if (n.text.isNotEmpty()) append(" text:${n.text.length}")
        if (n.description.isNotEmpty()) append(" desc:${n.description.length}")
        if (n.clickable) append(" click")
        if (n.scrollable) append(" scroll(${if (n.canScrollBackward) "<" else ""}${if (n.canScrollForward) ">" else ""})")
        if (n.childCount > 0) append(" kids=${n.childCount}")
        if (n.columnCount >= 0) append(" grid=${n.rowCount}x${n.columnCount}")
        n.progress?.let { append(" progress=%.2f".format(java.util.Locale.ROOT, it)) }
        appendLine()
    }
}
