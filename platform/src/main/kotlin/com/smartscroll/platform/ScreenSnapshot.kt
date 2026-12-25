package com.smartscroll.platform

/** Integer rectangle in screen pixels. */
data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2
    val isEmpty get() = width <= 0 || height <= 0
}

/** Platform-neutral copy of one visible accessibility node. */
data class UiNode(
    val index: Int,
    val bounds: Bounds,
    val className: String = "",
    /** Resource entry name without the package, e.g. "reel_recycler". Often empty or obfuscated. */
    val viewId: String = "",
    val text: String = "",
    val description: String = "",
    val clickable: Boolean = false,
    val scrollable: Boolean = false,
    val editable: Boolean = false,
    val focused: Boolean = false,
    val canScrollForward: Boolean = false,
    val canScrollBackward: Boolean = false,
    val rowCount: Int = -1,
    val columnCount: Int = -1,
    /** Seek/progress position in 0..1 when the app exposes one. */
    val progress: Float? = null,
    /** Index of the parent node, or -1. */
    val parent: Int = -1,
    /** All children, including ones that are clipped and therefore missing from the snapshot. */
    val childCount: Int = 0,
) {
    val label get() = text.ifBlank { description }
}

/** An immutable picture of the visible UI. It lives in memory only and is never persisted. */
data class ScreenSnapshot(
    val packageName: String,
    val width: Int,
    val height: Int,
    val nodes: List<UiNode>,
) {
    /** Nodes whose centre is on screen; this drops neighbouring posts preloaded by the feed pager. */
    val onScreen: List<UiNode> by lazy {
        nodes.filter {
            !it.bounds.isEmpty && it.bounds.centerX in 0 until width && it.bounds.centerY in 0 until height
        }
    }
}
