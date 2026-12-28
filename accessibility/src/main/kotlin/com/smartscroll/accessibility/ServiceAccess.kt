package com.smartscroll.accessibility

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Tells a missing permission apart from a service the phone closed, and restarts the latter when allowed. */
object ServiceAccess {
    private const val TAG = "SmartScroll"
    private const val CONNECT_MS = 5_000L
    private const val SWITCH_MS = 700L
    private val lock = Mutex()

    /**
     * Reads the switch itself. AccessibilityManager lists only services that are running, so after the
     * phone kills this one it would look as if the permission had been taken away.
     */
    fun isEnabled(context: Context): Boolean = enabledServices(context).any { isOurs(it, context.packageName) }

    /** Only true after the owner granted it from a computer; see the README. */
    fun canRepair(context: Context) =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Waits for a service that is still starting, then restarts it if possible. False when it is not running. */
    suspend fun connect(context: Context): Boolean {
        if (AutomationController.serviceConnected.value) return true
        if (!isEnabled(context)) return false
        if (awaitConnection()) return true
        return lock.withLock {
            if (AutomationController.serviceConnected.value) return@withLock true
            if (!canRepair(context)) return@withLock false
            runCatching { withContext(NonCancellable) { switchOffAndOn(context) } }
                .onFailure { Log.w(TAG, "Could not restart the service", it) }
            awaitConnection()
        }
    }

    private suspend fun awaitConnection() =
        withTimeoutOrNull(CONNECT_MS) { AutomationController.serviceConnected.first { it } } == true

    /** What the user would do by hand. Other apps' services stay as they are. */
    private suspend fun switchOffAndOn(context: Context) {
        val ours = enabledServices(context).firstOrNull { isOurs(it, context.packageName) } ?: return
        write(context, enabledServices(context) - ours)
        try {
            delay(SWITCH_MS)
        } finally {
            write(context, (enabledServices(context) - ours) + ours)
        }
        Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        Log.i(TAG, "Service switched off and on")
    }

    private fun enabledServices(context: Context): List<String> =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty().split(':').filter { it.isNotBlank() }

    private fun write(context: Context, services: List<String>) {
        Settings.Secure.putString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, services.joinToString(":"),
        )
    }

    private fun isOurs(entry: String, packageName: String) =
        ComponentName.unflattenFromString(entry)?.packageName == packageName
}
