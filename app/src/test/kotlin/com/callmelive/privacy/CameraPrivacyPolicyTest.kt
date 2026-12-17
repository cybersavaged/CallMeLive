package com.callmelive.privacy

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CameraPrivacyPolicyTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `application does not declare the internet permission`() {
        assertTrue(CameraPrivacyPolicy.hasNoInternetPermission(context))
    }

    @Test
    fun `privacy constants keep all processing local`() {
        assertFalse(CameraPrivacyPolicy.FRAMES_LEAVE_DEVICE)
        assertFalse(CameraPrivacyPolicy.REMOTE_FACE_PROCESSING)
        assertFalse(CameraPrivacyPolicy.RAW_FRAMES_IN_LOGS)
    }
}
