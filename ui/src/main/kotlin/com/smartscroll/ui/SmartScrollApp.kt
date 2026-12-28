package com.smartscroll.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartscroll.accessibility.AutomationController
import com.smartscroll.accessibility.RunMode
import com.smartscroll.accessibility.RunState
import com.smartscroll.accessibility.ScreenCaptureService
import com.smartscroll.accessibility.ServiceAccess
import com.smartscroll.platform.Platform
import com.smartscroll.scrolling.VideoMode
import com.smartscroll.settings.SettingsRepository
import com.smartscroll.settings.UserSettings
import com.smartscroll.statistics.Statistics
import com.smartscroll.statistics.StatisticsRepository
import kotlinx.coroutines.launch

internal enum class Tab(val label: String, val icon: Int) {
    HOME("Home", R.drawable.ic_home),
    SETTINGS("Settings", R.drawable.ic_tune),
    STATISTICS("Statistics", R.drawable.ic_stats),
    ACCESS("Access", R.drawable.ic_shield),
}

/** Root composable: collects state and wires platform actions; the screens themselves are stateless. */
@Composable
fun SmartScrollApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsRepo = remember { SettingsRepository(context) }
    val statsRepo = remember { StatisticsRepository(context) }

    val settings by settingsRepo.settings.collectAsStateWithLifecycle(UserSettings())
    val stats by statsRepo.statistics.collectAsStateWithLifecycle(Statistics())
    val run by AutomationController.runState.collectAsStateWithLifecycle()
    val live by AutomationController.live.collectAsStateWithLifecycle()
    val connected by AutomationController.serviceConnected.collectAsStateWithLifecycle()
    val decisions by AutomationController.decisions.collectAsStateWithLifecycle()
    val report by AutomationController.layoutReport.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var enabledInSettings by remember { mutableStateOf(false) }
    var canRepair by remember { mutableStateOf(false) }
    var resumes by remember { mutableIntStateOf(0) }
    var installed by remember { mutableStateOf(emptySet<Platform>()) }
    LifecycleResumeEffect(Unit) {
        enabledInSettings = ServiceAccess.isEnabled(context)
        canRepair = ServiceAccess.canRepair(context)
        resumes++
        installed = Platform.entries.filter { context.launchIntent(it) != null }.toSet()
        onPauseOrDispose { }
    }
    // Android needs a moment to connect the service after the app starts; don't report that as a problem.
    // If it stays away the phone closed it, and it is restarted here when that is allowed.
    var waited by remember { mutableStateOf(false) }
    LaunchedEffect(connected, enabledInSettings, resumes) {
        waited = false
        if (!connected && enabledInSettings) ServiceAccess.connect(context)
        waited = true
    }
    val access = when {
        connected -> AccessState.ON
        !enabledInSettings -> AccessState.OFF
        waited -> AccessState.STOPPED
        else -> AccessState.ON
    }
    // Android shows its own question; without a yes SmartScroll runs as before.
    val capture = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (AutomationController.start()) {
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) ScreenCaptureService.start(context, result.resultCode, data)
            else Toast.makeText(context, "Started without exact video endings", Toast.LENGTH_LONG).show()
        } else tab = Tab.ACCESS
    }
    var starting by remember { mutableStateOf(false) }
    /** Runs [action] once the service is there. Right after opening the app it may still be connecting. */
    fun whenConnected(action: () -> Unit) {
        if (starting) return
        starting = true
        scope.launch {
            try {
                if (!connected && ServiceAccess.isEnabled(context)) Toast.makeText(context, "Connecting…", Toast.LENGTH_SHORT).show()
                if (ServiceAccess.connect(context)) action() else tab = Tab.ACCESS
            } finally {
                starting = false
            }
        }
    }
    BackHandler(tab != Tab.HOME) { tab = Tab.HOME }

    Shell(tab, { tab = it }) {
        when (tab) {
            Tab.HOME -> HomeScreen(
                run, live, settings, access, installed,
                onStartStop = {
                    if (run != RunState.STOPPED) AutomationController.stop()
                    else whenConnected {
                        if (settings.exactEndings && settings.videoMode != VideoMode.FIXED) capture.launch(context.captureQuestion())
                        else AutomationController.start()
                    }
                },
                onOpenSettings = { tab = Tab.SETTINGS },
                onOpenAccess = { tab = Tab.ACCESS },
                onLaunch = { p -> context.launchIntent(p)?.let(context::startSafely) },
                onWatchStories = { p ->
                    whenConnected {
                        if (AutomationController.start(RunMode.STORIES)) context.launchIntent(p)?.let(context::startSafely)
                    }
                },
                onExactEndings = { scope.launch { settingsRepo.update { it.copy(exactEndings = true) } } },
            )
            Tab.SETTINGS -> SettingsScreen(settings) { change -> scope.launch { settingsRepo.update(change) } }
            Tab.STATISTICS -> StatisticsScreen(
                stats, decisions, report != null,
                onReset = { scope.launch { statsRepo.clear() } },
                onCopyLayout = {
                    report?.let {
                        context.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("SmartScroll layout", it))
                    }
                },
            )
            Tab.ACCESS -> AccessScreen(
                access, Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true), settings.disclosureAccepted,
                showRestrictedHelp = Build.VERSION.SDK_INT >= 33,
                showScreenshotNote = Build.VERSION.SDK_INT < 30,
                onAcceptAndOpen = {
                    scope.launch { settingsRepo.update { it.copy(disclosureAccepted = true) } }
                    context.startSafely(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                },
                onOpenAppInfo = {
                    context.startSafely(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                },
                canRepair = canRepair,
            )
        }
    }
}

@Composable
internal fun Shell(tab: Tab, onTab: (Tab) -> Unit, content: @Composable () -> Unit) {
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach {
                    NavigationBarItem(
                        selected = it == tab,
                        onClick = { onTab(it) },
                        icon = { Icon(painterResource(it.icon), null) },
                        label = { Text(it.label) },
                    )
                }
            }
        },
    ) { padding -> Box(Modifier.padding(padding)) { content() } }
}

private fun Context.captureQuestion(): Intent {
    val manager = getSystemService(MediaProjectionManager::class.java)
    return if (Build.VERSION.SDK_INT >= 34) manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
    else manager.createScreenCaptureIntent()
}

private fun Context.launchIntent(p: Platform): Intent? =
    p.packages.firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }

private fun Context.startSafely(intent: Intent) {
    try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        // Some vendor builds hide this screen; the on-screen instructions still apply.
    }
}
