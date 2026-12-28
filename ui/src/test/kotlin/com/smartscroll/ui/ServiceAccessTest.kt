package com.smartscroll.ui

import android.Manifest
import android.app.Application
import android.provider.Settings
import com.smartscroll.accessibility.ServiceAccess
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** No service ever runs in these tests, which is the situation after the phone has closed it. */
@RunWith(RobolectricTestRunner::class)
class ServiceAccessTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val ours = "${app.packageName}/com.smartscroll.accessibility.SmartScrollService"
    private val other = "com.example.reader/.ReaderService"

    private var switches: String?
        get() = Settings.Secure.getString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        set(value) { Settings.Secure.putString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, value) }

    @Test fun aClosedServiceStillCountsAsPermitted() {
        switches = "$other:$ours"
        assertTrue(ServiceAccess.isEnabled(app))
    }

    @Test fun missingPermissionIsReported() {
        for (value in listOf(null, "", other)) {
            switches = value
            assertFalse("$value", ServiceAccess.isEnabled(app))
        }
    }

    @Test fun neverSwitchesItselfOnWithoutPermissionFromTheUser() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        switches = other
        assertFalse(ServiceAccess.connect(app))
        assertEquals(other, switches)
    }

    @Test fun restartingKeepsEveryServiceSwitchedOn() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        switches = "$ours:$other"
        assertFalse("nothing connects in a test", ServiceAccess.connect(app))
        assertEquals(setOf(ours, other), switches!!.split(':').toSet())
    }
}
