package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import coil.compose.AsyncImage
import com.example.R
import com.example.auth.OtpAuthClient
import com.example.auth.attemptAutoSignIn
import com.example.auth.getAppSigningSha1
import com.example.auth.onGoogleSignInClicked
import com.example.auth.signInWithOtpCustomToken
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class AuthMethod {
    PHONE_OTP,
    GOOGLE,
}

@Composable
fun AuthScreen(
    onAuthSuccess: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var selectedMethod by remember { mutableStateOf(AuthMethod.PHONE_OTP) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showSha1OnError by remember { mutableStateOf(false) }

    var phoneInput by remember { mutableStateOf("") }
    var otpSentTo by remember { mutableStateOf<String?>(null) }
    var otpCode by remember { mutableStateOf("") }
    var resendSeconds by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = onAuthSuccess,
            onUnauthenticated = {},
            scope = scope,
        )
    }

    LaunchedEffect(resendSeconds) {
        if (resendSeconds > 0) {
            delay(1000L)
            resendSeconds -= 1
        }
    }

    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_auth_hero_1798562829923)
    } else {
        null
    }

    fun requestOtpSend() {
        errorMessage = null
        showSha1OnError = false
        isLoading = true
        scope.launch {
            OtpAuthClient.sendOtp(phoneInput)
                .onSuccess { result ->
                    otpSentTo = result.normalizedPhone
                    otpCode = ""
                    resendSeconds = 60
                    isLoading = false
                }
                .onFailure { err ->
                    isLoading = false
                    errorMessage = err.localizedMessage ?: context.getString(R.string.error_generic)
                }
        }
    }

    fun requestOtpVerify() {
        val targetPhone = otpSentTo ?: phoneInput
        errorMessage = null
        showSha1OnError = false
        isLoading = true
        scope.launch {
            OtpAuthClient.verifyOtp(targetPhone, otpCode)
                .onSuccess { customToken ->
                    signInWithOtpCustomToken(customToken)
                        .onSuccess {
                            isLoading = false
                            onAuthSuccess()
                        }
                        .onFailure { err ->
                            isLoading = false
                            val detail = err.localizedMessage?.takeIf { it.isNotBlank() }
                            errorMessage = if (detail != null) {
                                "${context.getString(R.string.otp_signin_failed)}\n$detail"
                            } else {
                                context.getString(R.string.otp_signin_failed)
                            }
                        }
                }
                .onFailure { err ->
                    isLoading = false
                    errorMessage = err.localizedMessage ?: context.getString(R.string.error_generic)
                }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.background,
                    )
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    shadowElevation = 6.dp,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AsyncImage(
                        model = R.drawable.img_auth_hero_1798562829923,
                        contentDescription = stringResource(R.string.app_name),
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f),
                    )
                }

                Spacer(Modifier.height(16.dp))

                Surface(
                    shape = CircleShape,
                    shadowElevation = 6.dp,
                    modifier = Modifier.size(64.dp),
                ) {
                    AsyncImage(
                        model = R.drawable.img_mamun_logo,
                        contentDescription = stringResource(R.string.app_name),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape),
                    )
                }

                Spacer(Modifier.height(10.dp))

                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.app_tagline),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.sign_in_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Spacer(Modifier.height(18.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FeatureRow(
                        icon = Icons.Rounded.Bolt,
                        title = stringResource(R.string.feature_realtime_title),
                        description = stringResource(R.string.feature_realtime_desc),
                    )
                    FeatureRow(
                        icon = Icons.Rounded.AlternateEmail,
                        title = stringResource(R.string.feature_private_title),
                        description = stringResource(R.string.feature_private_desc),
                    )
                    FeatureRow(
                        icon = Icons.Rounded.Lock,
                        title = stringResource(R.string.feature_google_title),
                        description = stringResource(R.string.feature_google_desc),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 14.dp),
                ) {
                    SegmentedButton(
                        selected = selectedMethod == AuthMethod.PHONE_OTP,
                        onClick = {
                            if (!isLoading) {
                                selectedMethod = AuthMethod.PHONE_OTP
                                errorMessage = null
                                showSha1OnError = false
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.Sms,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("auth_method_phone_tab"),
                    ) {
                        Text(stringResource(R.string.login_tab_phone))
                    }
                    SegmentedButton(
                        selected = selectedMethod == AuthMethod.GOOGLE,
                        onClick = {
                            if (!isLoading) {
                                selectedMethod = AuthMethod.GOOGLE
                                errorMessage = null
                                showSha1OnError = false
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("auth_method_google_tab"),
                    ) {
                        Text(stringResource(R.string.login_tab_google))
                    }
                }

                errorMessage?.let { msg ->
                    val sha1 = remember(context) { getAppSigningSha1(context) }
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 14.dp),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = msg,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (showSha1OnError && !sha1.isNullOrBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "APK SHA-1:\n$sha1",
                                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                                Spacer(Modifier.height(6.dp))
                                TextButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("SHA-1", sha1))
                                        Toast.makeText(context, "SHA-1 কপি হয়েছে", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.testTag("copy_sha1_button"),
                                ) {
                                    Text("SHA-1 কপি করুন")
                                }
                            }
                        }
                    }
                }

                if (selectedMethod == AuthMethod.PHONE_OTP) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(22.dp),
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            val activeSentPhone = otpSentTo
                            if (activeSentPhone == null) {
                                OutlinedTextField(
                                    value = phoneInput,
                                    onValueChange = { if (it.length <= 16) phoneInput = it },
                                    label = { Text(stringResource(R.string.otp_phone_label)) },
                                    placeholder = { Text(stringResource(R.string.otp_phone_hint)) },
                                    leadingIcon = { Icon(Icons.Rounded.Phone, contentDescription = null) },
                                    supportingText = { Text(stringResource(R.string.otp_helper_note)) },
                                    singleLine = true,
                                    enabled = !isLoading,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("otp_phone_input"),
                                )
                                Button(
                                    onClick = { requestOtpSend() },
                                    enabled = !isLoading && phoneInput.isNotBlank(),
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(54.dp)
                                        .testTag("otp_send_button"),
                                ) {
                                    if (isLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(22.dp),
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            strokeWidth = 2.5.dp,
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Sms,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.otp_send_button),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            } else {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = stringResource(R.string.otp_sent_notice, "+$activeSentPhone"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(12.dp),
                                    )
                                }
                                OutlinedTextField(
                                    value = otpCode,
                                    onValueChange = { next ->
                                        val digits = OtpAuthClient.toAsciiDigits(next).filter { it.isDigit() }
                                        if (digits.length <= 6) otpCode = digits
                                    },
                                    label = { Text(stringResource(R.string.otp_code_label)) },
                                    placeholder = { Text(stringResource(R.string.otp_code_hint)) },
                                    singleLine = true,
                                    enabled = !isLoading,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("otp_code_input"),
                                )
                                Button(
                                    onClick = { requestOtpVerify() },
                                    enabled = !isLoading && otpCode.length == 6,
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(54.dp)
                                        .testTag("otp_verify_button"),
                                ) {
                                    if (isLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(22.dp),
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            strokeWidth = 2.5.dp,
                                        )
                                    } else {
                                        Text(
                                            text = stringResource(R.string.otp_verify_button),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TextButton(
                                        onClick = {
                                            otpSentTo = null
                                            otpCode = ""
                                            errorMessage = null
                                            resendSeconds = 0
                                        },
                                        enabled = !isLoading,
                                        modifier = Modifier.testTag("otp_change_number_button"),
                                    ) {
                                        Text(stringResource(R.string.otp_change_number))
                                    }
                                    TextButton(
                                        onClick = { requestOtpSend() },
                                        enabled = !isLoading && resendSeconds == 0,
                                        modifier = Modifier.testTag("otp_resend_button"),
                                    ) {
                                        Text(
                                            if (resendSeconds > 0) {
                                                stringResource(R.string.otp_resend_wait, resendSeconds)
                                            } else {
                                                stringResource(R.string.otp_resend_button)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Button(
                        onClick = {
                            errorMessage = null
                            showSha1OnError = false
                            isLoading = true
                            onGoogleSignInClicked(
                                context = context,
                                credentialManager = credentialManager,
                                onAuthSuccess = {
                                    isLoading = false
                                    onAuthSuccess()
                                },
                                onAuthError = { err ->
                                    isLoading = false
                                    showSha1OnError = true
                                    errorMessage = err
                                },
                                scope = scope,
                                onAuthCancelled = { detail ->
                                    isLoading = false
                                    showSha1OnError = true
                                    errorMessage = if (detail.isNullOrBlank()) {
                                        context.getString(R.string.auth_error_cancelled)
                                    } else {
                                        "${context.getString(R.string.auth_error_cancelled)}\n$detail"
                                    }
                                },
                            )
                        },
                        enabled = !isLoading,
                        shape = RoundedCornerShape(18.dp),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("google_sign_in_button"),
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.5.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.sign_in_with_google),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureRow(
    icon: ImageVector,
    title: String,
    description: String,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
