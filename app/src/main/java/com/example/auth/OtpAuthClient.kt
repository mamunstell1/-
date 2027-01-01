package com.example.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class OtpSendResult(
    val normalizedPhone: String,
    val expiresInSeconds: Int,
)

class OtpApiException(
    val userMessage: String,
    val statusCode: Int = 0,
) : Exception(userMessage)

object OtpAuthClient {
    const val BASE_URL = "https://sms-xu71.onrender.com"

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val bnDigitMap = mapOf(
        '০' to '0',
        '১' to '1',
        '২' to '2',
        '৩' to '3',
        '৪' to '4',
        '৫' to '5',
        '৬' to '6',
        '৭' to '7',
        '৮' to '8',
        '৯' to '9',
    )

    fun toAsciiDigits(raw: String): String =
        raw.map { ch -> bnDigitMap[ch] ?: ch }.joinToString("")

    fun normalizeBdPhone(raw: String): String? {
        val digits = toAsciiDigits(raw).filter { it.isDigit() }
        return when {
            Regex("^01[3-9]\\d{8}$").matches(digits) -> "88$digits"
            Regex("^8801[3-9]\\d{8}$").matches(digits) -> digits
            else -> null
        }
    }

    suspend fun sendOtp(rawPhone: String): Result<OtpSendResult> = withContext(Dispatchers.IO) {
        val phone = normalizeBdPhone(rawPhone)
            ?: return@withContext Result.failure(
                OtpApiException("সঠিক বাংলাদেশি মোবাইল নাম্বার দিন (যেমন: 01712345678)")
            )

        val payload = JSONObject().put("phone", phone).toString()
        val request = Request.Builder()
            .url("$BASE_URL/send-otp")
            .post(payload.toRequestBody(jsonMediaType))
            .header("Accept", "application/json")
            .build()

        executeJsonRequest(request) { json ->
            val expires = json.optInt("expiresInSeconds", 300).coerceAtLeast(60)
            OtpSendResult(normalizedPhone = phone, expiresInSeconds = expires)
        }
    }

    suspend fun verifyOtp(rawPhone: String, rawCode: String): Result<String> = withContext(Dispatchers.IO) {
        val phone = normalizeBdPhone(rawPhone)
            ?: return@withContext Result.failure(
                OtpApiException("সঠিক বাংলাদেশি মোবাইল নাম্বার দিন")
            )
        val code = toAsciiDigits(rawCode).filter { it.isDigit() }
        if (code.length != 6) {
            return@withContext Result.failure(
                OtpApiException("৬ সংখ্যার সঠিক OTP কোড দিন")
            )
        }

        val payload = JSONObject()
            .put("phone", phone)
            .put("code", code)
            .toString()

        val request = Request.Builder()
            .url("$BASE_URL/verify-otp")
            .post(payload.toRequestBody(jsonMediaType))
            .header("Accept", "application/json")
            .build()

        executeJsonRequest(request) { json ->
            val customToken = json.optString("customToken").trim()
            if (customToken.isBlank()) {
                throw OtpApiException("সার্ভার থেকে লগইন টোকেন পাওয়া যায়নি।")
            }
            customToken
        }
    }

    private fun <T> executeJsonRequest(
        request: Request,
        parser: (JSONObject) -> T,
    ): Result<T> = try {
        client.newCall(request).execute().use { response ->
            val bodyText = response.body?.string().orEmpty()
            val json = try {
                if (bodyText.isNotBlank()) JSONObject(bodyText) else JSONObject()
            } catch (_: Exception) {
                JSONObject()
            }

            if (response.isSuccessful) {
                Result.success(parser(json))
            } else {
                val serverError = json.optString("error").trim()
                val message = when {
                    response.code == 503 || serverError.equals("OTP server is not configured", ignoreCase = true) ->
                        "OTP সার্ভারটি এখনো সম্পূর্ণ কনফিগার করা হয়নি। Render-এ Environment Variables সেট করে আবার চেষ্টা করুন।"
                    serverError.isNotBlank() -> serverError
                    else -> "সার্ভার ত্রুটি (${response.code})। কিছুক্ষণ পর আবার চেষ্টা করুন।"
                }
                Result.failure(OtpApiException(message, response.code))
            }
        }
    } catch (e: OtpApiException) {
        Result.failure(e)
    } catch (_: IOException) {
        Result.failure(
            OtpApiException("ইন্টারনেট বা OTP সার্ভারে সংযোগ পাওয়া যায়নি। কয়েক সেকেন্ড পর আবার চেষ্টা করুন।")
        )
    } catch (_: Exception) {
        Result.failure(OtpApiException("অনুরোধটি সম্পন্ন করা যায়নি। আবার চেষ্টা করুন।"))
    }
}
