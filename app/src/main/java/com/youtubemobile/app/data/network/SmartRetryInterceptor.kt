package com.youtubemobile.app.data.network

import com.google.gson.JsonParser
import com.youtubemobile.app.domain.model.AppNetworkError
import okhttp3.Interceptor
import okhttp3.Response
import retrofit2.HttpException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import kotlin.math.min
import kotlin.random.Random

/**
 * Direct HTTPS guard + bounded exponential backoff retry interceptor.
 * - Rejects non-HTTPS traffic (no insecure cleartext or untrusted relays).
 * - Retries transient network errors / 502-504 at most [maxRetries] times on idempotent GET calls.
 * - NEVER retries SSL failures, 401, 403 quota blocks, or 429 rate limits in an infinite loop.
 */
class SmartRetryInterceptor(
    private val maxRetries: Int = 2,
    private val initialBackoffMs: Long = 350L
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.isHttps) {
            throw IOException("Direct HTTPS required; blocked non-HTTPS request to ${request.url.host}")
        }

        val isIdempotent = request.method.equals("GET", ignoreCase = true) ||
            request.method.equals("HEAD", ignoreCase = true)

        var attempt = 0
        var lastException: IOException? = null

        while (true) {
            try {
                val response = chain.proceed(request)
                if (!isIdempotent || attempt >= maxRetries || !isRetryableStatusCode(response.code)) {
                    return response
                }
                response.close()
            } catch (e: IOException) {
                if (e is SSLHandshakeException || e is SSLException || e.cause is CertificateException) {
                    // Never retry or bypass TLS/SSL certificate failures
                    throw e
                }
                lastException = e
                if (!isIdempotent || attempt >= maxRetries || !isRetryableException(e)) {
                    throw e
                }
            }

            attempt++
            val backoff = min(2_500L, initialBackoffMs * (1L shl (attempt - 1))) +
                Random.nextLong(40L, 160L)
            try {
                Thread.sleep(backoff)
            } catch (ie: InterruptedException) {
                Thread.currentThread().interrupt()
                throw lastException ?: IOException("Retry interrupted", ie)
            }
        }
    }

    private fun isRetryableStatusCode(code: Int): Boolean =
        code == 502 || code == 503 || code == 504

    private fun isRetryableException(e: IOException): Boolean =
        e is SocketTimeoutException || e is ConnectException
}

object NetworkErrorClassifier {

    fun classify(throwable: Throwable, isConnected: Boolean = true): AppNetworkError {
        if (!isConnected) {
            return AppNetworkError.Offline()
        }
        return when (throwable) {
            is UnknownHostException -> AppNetworkError.DnsFailure()
            is SSLHandshakeException, is SSLException -> AppNetworkError.SslHandshakeFailure()
            is SocketTimeoutException -> AppNetworkError.Timeout()
            is HttpException -> classifyHttp(
                code = throwable.code(),
                errorBody = runCatching { throwable.response()?.errorBody()?.string() }.getOrNull()
            )
            is ConnectException -> AppNetworkError.Offline("Không thể kết nối tới máy chủ Google. Vui lòng kiểm tra mạng.")
            else -> {
                if (throwable.cause is CertificateException || throwable.cause is SSLException) {
                    AppNetworkError.SslHandshakeFailure()
                } else {
                    AppNetworkError.Unknown(throwable.localizedMessage ?: "Đã xảy ra lỗi kết nối không xác định.")
                }
            }
        }
    }

    fun classifyHttp(code: Int, errorBody: String?): AppNetworkError {
        val parsedReason = extractGoogleErrorReason(errorBody)
        val parsedMessage = extractGoogleErrorMessage(errorBody)

        return when (code) {
            401 -> AppNetworkError.Unauthorized()
            403 -> {
                val friendly = when (parsedReason) {
                    "quotaExceeded", "dailyLimitExceeded" ->
                        "YouTube Data API v3 đã hết hạn mức (Quota) trong ngày trên Google Cloud Project của bạn. Các luồng Media3 4K mở và dữ liệu cache vẫn hoạt động bình thường."
                    "accessNotConfigured" ->
                        "YouTube Data API v3 chưa được bật trên Google Cloud Project này. Hãy bật API trong Google Cloud Console."
                    "youtubeSignupRequired" ->
                        "Tài khoản Google này chưa khởi tạo kênh YouTube nên chưa thể thực hiện thao tác ghi."
                    "commentsDisabled" ->
                        "Chủ sở hữu video đã tắt tính năng bình luận."
                    "keyInvalid" ->
                        "YouTube Data API Key không hợp lệ hoặc bị giới hạn SHA-1/Package Name."
                    else -> parsedMessage ?: "Truy cập bị từ chối bởi chính sách Google API (HTTP 403)."
                }
                AppNetworkError.QuotaOrForbidden(reason = parsedReason ?: "forbidden", userMessage = friendly)
            }
            429 -> AppNetworkError.RateLimited()
            else -> AppNetworkError.HttpError(
                code = code,
                userMessage = parsedMessage ?: "Lỗi phản hồi máy chủ HTTP $code."
            )
        }
    }

    private fun extractGoogleErrorReason(body: String?): String? {
        if (body.isNullOrBlank()) return null
        return runCatching {
            val root = JsonParser.parseString(body).asJsonObject
            val errors = root.getAsJsonObject("error")?.getAsJsonArray("errors")
            errors?.firstOrNull()?.asJsonObject?.get("reason")?.asString
        }.getOrNull()
    }

    private fun extractGoogleErrorMessage(body: String?): String? {
        if (body.isNullOrBlank()) return null
        return runCatching {
            val root = JsonParser.parseString(body).asJsonObject
            root.getAsJsonObject("error")?.get("message")?.asString
        }.getOrNull()
    }
}
