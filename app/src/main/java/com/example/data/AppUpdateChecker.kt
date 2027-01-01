package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.example.BuildConfig
import com.example.R

data class AppUpdateInfo(
    val latestVersionCode: Int,
    val latestVersionName: String,
    val minSupportedVersionCode: Int,
    val downloadUrl: String,
    val releaseNotes: String,
) {
    val isUpdateAvailable: Boolean
        get() = latestVersionCode > BuildConfig.VERSION_CODE

    val isForceUpdate: Boolean
        get() = minSupportedVersionCode > BuildConfig.VERSION_CODE

    val hasValidDownloadUrl: Boolean
        get() = isSafeHttpsUrl(downloadUrl)
}

sealed interface AppUpdateCheckState {
    data object Idle : AppUpdateCheckState
    data object Checking : AppUpdateCheckState
    data object UpToDate : AppUpdateCheckState
    data class UpdateAvailable(
        val info: AppUpdateInfo,
        val dismissed: Boolean = false,
    ) : AppUpdateCheckState
    data class Error(val message: String) : AppUpdateCheckState
}

fun isSafeHttpsUrl(raw: String): Boolean {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return false
    return try {
        val uri = Uri.parse(trimmed)
        uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
    } catch (_: Exception) {
        false
    }
}

fun openSafeUpdateUrl(context: Context, rawUrl: String) {
    if (!isSafeHttpsUrl(rawUrl)) {
        Toast.makeText(context, context.getString(R.string.update_no_link_notice), Toast.LENGTH_LONG).show()
        return
    }
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(rawUrl.trim())).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, context.getString(R.string.update_no_link_notice), Toast.LENGTH_LONG).show()
    }
}
