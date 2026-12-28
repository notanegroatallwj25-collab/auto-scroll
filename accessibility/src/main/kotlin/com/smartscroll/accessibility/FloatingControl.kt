package com.smartscroll.accessibility

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.smartscroll.platform.Bounds

/**
 * Small draggable pill with pause and stop, shown over the video app while automation is on.
 * An accessibility overlay needs no extra permission. It also learns that a touch happened elsewhere;
 * Android withholds where, and only the fact is used. Main thread only.
 */
@SuppressLint("ClickableViewAccessibility", "SetTextI18n")
internal class FloatingControl(
    private val context: Context,
    private val onTogglePause: () -> Unit,
    private val onStop: () -> Unit,
    private val onTouch: () -> Unit,
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val status = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = 13f
        maxLines = 1
        minWidth = dp(76)
        setPadding(dp(4), 0, dp(8), 0)
    }
    private val toggle = button(R.drawable.ic_overlay_pause, context.getString(R.string.overlay_pause), onTogglePause)
    private val root = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = dp(26).toFloat()
            setColor(0xF01B1A22.toInt())
            setStroke(dp(1), 0x33FFFFFF)
        }
        addView(toggle)
        addView(status)
        addView(button(R.drawable.ic_overlay_stop, context.getString(R.string.overlay_stop), onStop))
    }
    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        x = dp(12)
        y = dp(96)
    }
    private var shown = false

    init {
        var startX = 0; var startY = 0; var downX = 0f; var downY = 0f
        root.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_OUTSIDE -> onTouch()
                MotionEvent.ACTION_DOWN -> { startX = params.x; startY = params.y; downX = e.rawX; downY = e.rawY }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (e.rawX - downX).toInt()
                    params.y = startY + (e.rawY - downY).toInt()
                    applyParams()
                }
            }
            true
        }
    }

    private fun button(icon: Int, label: String, action: () -> Unit) = ImageView(context).apply {
        setImageResource(icon)
        contentDescription = label
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        setPadding(dp(13), dp(13), dp(13), dp(13))
        setOnClickListener { action() }
    }

    fun show() {
        if (shown) return
        runCatching { windowManager.addView(root, params) }
            .onSuccess { shown = true }
            .onFailure { Log.w(TAG, "Floating control unavailable", it) }
    }

    fun hide() {
        if (!shown) return
        shown = false
        runCatching { windowManager.removeView(root) }
    }

    fun update(text: String, paused: Boolean, keepScreenOn: Boolean) {
        show() // tries again when Android refused it before
        if (status.text.toString() != text) status.text = text
        toggle.setImageResource(if (paused) R.drawable.ic_overlay_play else R.drawable.ic_overlay_pause)
        toggle.contentDescription = context.getString(if (paused) R.string.overlay_resume else R.string.overlay_pause)
        // Photo posts do not keep the display awake by themselves.
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        val flags = if (keepScreenOn) params.flags or flag else params.flags and flag.inv()
        if (flags != params.flags) {
            params.flags = flags
            applyParams()
        }
    }

    /** The system may have removed the window already; that must not crash the service. */
    private fun applyParams() {
        if (shown) runCatching { windowManager.updateViewLayout(root, params) }
    }

    /** Area to ignore in screenshots, or null when hidden. */
    fun bounds(): Bounds? {
        if (!shown || root.width == 0) return null
        val at = IntArray(2).also(root::getLocationOnScreen)
        return Bounds(at[0], at[1], at[0] + root.width, at[1] + root.height)
    }

    private companion object { const val TAG = "SmartScroll" }
}
