package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.example.R
import com.example.data.PhoneUtils

fun launchSystemDialer(context: Context, rawPhoneNumber: String): Boolean {
    val normalized = PhoneUtils.normalize(rawPhoneNumber)
    if (!PhoneUtils.isValid(normalized)) {
        Toast.makeText(context, context.getString(R.string.invalid_phone_error), Toast.LENGTH_SHORT).show()
        return false
    }
    return try {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$normalized")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    } catch (_: Exception) {
        Toast.makeText(context, context.getString(R.string.dialer_not_available), Toast.LENGTH_SHORT).show()
        false
    }
}
