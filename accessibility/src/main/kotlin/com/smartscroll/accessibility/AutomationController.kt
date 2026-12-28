package com.smartscroll.accessibility

import com.smartscroll.detection.ContentType
import com.smartscroll.platform.Platform
import com.smartscroll.scrolling.Phase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class RunState { STOPPED, RUNNING, PAUSED }

enum class RunMode { FEED, STORIES }

data class LiveStatus(
    val phase: Phase = Phase.STOPPED,
    val platform: Platform? = null,
    val type: ContentType? = null,
    val confidence: Int = 0,
    val elapsedMs: Long = 0,
    val totalMs: Long? = null,
)

/** One past classification. Reasons describe signals, never post content. */
data class Decision(val timeMs: Long, val platform: Platform, val type: ContentType, val confidence: Int, val reasons: List<String>)

/**
 * The only link between the UI and the service; both live in the same process.
 * Automation starts solely from [start], never after a reboot. The service calls it only to continue a
 * run that was cut short moments ago; see [RunMemory].
 */
object AutomationController {
    private val _runState = MutableStateFlow(RunState.STOPPED)
    private val _connected = MutableStateFlow(false)
    private val _live = MutableStateFlow(LiveStatus())
    private val _decisions = MutableStateFlow<List<Decision>>(emptyList())
    private val _layoutReport = MutableStateFlow<String?>(null)

    val runState: StateFlow<RunState> = _runState.asStateFlow()
    val serviceConnected: StateFlow<Boolean> = _connected.asStateFlow()
    val live: StateFlow<LiveStatus> = _live.asStateFlow()
    val decisions: StateFlow<List<Decision>> = _decisions.asStateFlow()
    /** Structure of the last inspected screen with all text removed, for tuning the adapters. */
    val layoutReport: StateFlow<String?> = _layoutReport.asStateFlow()

    /** What a run does; fixed until the next [start]. */
    @Volatile var mode = RunMode.FEED
        private set

    /** Returns false when the Accessibility Service is not enabled. */
    fun start(mode: RunMode = RunMode.FEED): Boolean {
        if (!_connected.value) return false
        this.mode = mode
        _runState.value = RunState.RUNNING
        return true
    }

    fun togglePause() = _runState.update {
        when (it) {
            RunState.RUNNING -> RunState.PAUSED
            RunState.PAUSED -> RunState.RUNNING
            RunState.STOPPED -> RunState.STOPPED
        }
    }

    fun stop() {
        _runState.value = RunState.STOPPED
    }

    private var service: Any? = null

    internal fun connected(by: Any) {
        service = by
        _connected.value = true
    }

    /** Ignored when a newer service instance has already taken over. Main thread only, like [connected]. */
    internal fun disconnected(by: Any) {
        if (service !== by) return
        service = null
        _connected.value = false
        stop()
    }

    internal fun publish(status: LiveStatus) {
        _live.value = status
    }

    internal fun publish(decision: Decision) = _decisions.update { (listOf(decision) + it).take(30) }

    internal fun publishLayout(report: String) {
        _layoutReport.value = report
    }
}
