package com.callmelive.ui

import android.Manifest
import android.view.View
import android.widget.Button
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.callmelive.CallMeLiveApplication
import com.callmelive.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = CallMeLiveApplication::class)
class MainActivityTest {

    @Test
    fun `shows permission overlay and disables controls when permission missing`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.permissionOverlay).visibility)
                val startStop = activity.findViewById<Button>(R.id.startStopButton)
                val switch = activity.findViewById<Button>(R.id.switchCameraButton)
                assertFalse(startStop.isEnabled)
                assertFalse(switch.isEnabled)
            }
        }
    }

    @Test
    fun `enables controls and hides overlay when permission granted`() {
        val app = ApplicationProvider.getApplicationContext<CallMeLiveApplication>()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.CAMERA)

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals(View.GONE, activity.findViewById<View>(R.id.permissionOverlay).visibility)
                val startStop = activity.findViewById<Button>(R.id.startStopButton)
                val switch = activity.findViewById<Button>(R.id.switchCameraButton)
                assertTrue(startStop.isEnabled)
                assertTrue(switch.isEnabled)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.cameraActiveBadge).visibility)
            }
        }
    }

    @Test
    fun `camera active badge is hidden while camera is stopped`() {
        val app = ApplicationProvider.getApplicationContext<CallMeLiveApplication>()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.CAMERA)

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals(View.GONE, activity.findViewById<View>(R.id.cameraActiveBadge).visibility)
                assertEquals(
                    activity.getString(R.string.status_idle),
                    (activity.findViewById<View>(R.id.statusText) as android.widget.TextView).text,
                )
            }
        }
    }
}
