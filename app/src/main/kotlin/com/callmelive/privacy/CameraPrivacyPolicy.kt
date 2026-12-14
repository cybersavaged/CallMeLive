package com.callmelive.privacy

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager

object CameraPrivacyPolicy {
    const val FRAMES_LEAVE_DEVICE = false
    const val REMOTE_FACE_PROCESSING = false
    const val RAW_FRAMES_IN_LOGS = false

    @Suppress("DEPRECATION")
    fun hasNoInternetPermission(context: Context): Boolean {
        val requested = runCatching {
            context.packageManager
                .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions
        }.getOrNull()
        return requested == null || requested.none { it == Manifest.permission.INTERNET }
    }
}
