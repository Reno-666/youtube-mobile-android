package com.youtubemobile.app.data.auth

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Base64
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.gson.JsonParser
import com.youtubemobile.app.data.local.AccountDao
import com.youtubemobile.app.data.local.AccountEntity
import com.youtubemobile.app.data.local.AppPreferencesDataStore
import com.youtubemobile.app.data.security.KeystoreCryptoManager
import com.youtubemobile.app.domain.model.GoogleUserAccount
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

sealed class OAuthFlowOutcome {
    data class Authorized(val account: GoogleUserAccount) : OAuthFlowOutcome()
    data class NeedsConsentResolution(
        val account: GoogleUserAccount?,
        val intentSender: IntentSender
    ) : OAuthFlowOutcome()
    data class Error(val message: String) : OAuthFlowOutcome()
}

data class PkcePair(
    val codeVerifier: String,
    val codeChallenge: String,
    val state: String
)

/**
 * Dual-Path Official Google Sign-In & OAuth 2.0 Manager (Zero WebView login, zero password storage):
 *
 * 1. Google Identity Services (CredentialManager + GIS AuthorizationClient):
 *    - Works seamlessly when Android OAuth Client (Package + SHA-1) and Web Client ID are configured.
 *    - Even without Web Client ID, attempts GIS AuthorizationClient directly for Android-only configs.
 *
 * 2. Official RFC 8252 System Browser OAuth 2.0 + PKCE (Loopback 127.0.0.1):
 *    - Works on 100% of Android devices (including Xiaomi HyperOS / MIUI / de-Googled ROMs) using a
 *      standard Google Cloud "Desktop app" OAuth Client ID — NO SHA-1 setup required!
 *    - Opens the real Chrome / System Browser (NEVER a WebView), exchanges PKCE code directly with
 *      https://oauth2.googleapis.com/token, stores encrypted access_token + refresh_token in
 *      Android Keystore, and auto-refreshes expired tokens silently.
 */
@Singleton
class GoogleAuthManager @Inject constructor(
    @ApplicationContext private val appContext: Context,
    @Named("mediaOkHttp") private val httpClient: OkHttpClient,
    private val accountDao: AccountDao,
    private val preferences: AppPreferencesDataStore,
    private val keystore: KeystoreCryptoManager
) {
    private val credentialManager: CredentialManager = CredentialManager.create(appContext)

    val accountsFlow: Flow<List<GoogleUserAccount>> = combine(
        accountDao.observeAccounts(),
        keystore.credentialsVersion
    ) { list, _ ->
        list.map { it.toDomain() }
    }

    val activeAccountFlow: Flow<GoogleUserAccount?> = combine(
        accountsFlow,
        preferences.settingsFlow
    ) { accounts, settings ->
        val activeEmail = settings.activeAccountEmail
        accounts.firstOrNull { it.email.equals(activeEmail, ignoreCase = true) }
            ?: accounts.firstOrNull()
    }

    fun getAppPackageName(): String = appContext.packageName

    fun getRuntimeSigningSha1(): String {
        return runCatching {
            val pm = appContext.packageManager
            val pkgInfo = pm.getPackageInfo(appContext.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val signingInfo = pkgInfo.signingInfo ?: return@runCatching "Không đọc được chữ ký APK"
            val certBytes = if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners.firstOrNull()?.toByteArray()
            } else {
                signingInfo.signingCertificateHistory.firstOrNull()?.toByteArray()
            } ?: return@runCatching "Không tìm thấy chứng chỉ ký"
            val digest = MessageDigest.getInstance("SHA-1").digest(certBytes)
            digest.joinToString(":") { "%02X".format(it) }
        }.getOrElse { "Không đọc được SHA-1" }
    }

    /**
     * Primary Google Identity Services Sign-In (Credential Manager + AuthorizationClient).
     */
    suspend fun signInWithGoogle(activityContext: Activity, addNewAccount: Boolean = false): OAuthFlowOutcome {
        val webClientId = keystore.getGoogleWebClientId()

        // If user entered a Desktop Client Secret alongside Client ID, route directly to System Browser PKCE!
        if (webClientId.isNotBlank() && keystore.getGoogleClientSecret().isNotBlank()) {
            return signInViaSystemBrowserPkce(activityContext)
        }

        // Path A: Full Credential Manager + GIS AuthorizationClient when Web Client ID is provided
        if (webClientId.isNotBlank()) {
            return try {
                val googleIdOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(webClientId)
                    .setAutoSelectEnabled(!addNewAccount)
                    .build()

                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(googleIdOption)
                    .build()

                val response = credentialManager.getCredential(
                    context = activityContext,
                    request = request
                )

                val credential = response.credential
                if (credential is CustomCredential &&
                    credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    val idTokenCred = GoogleIdTokenCredential.createFrom(credential.data)
                    val email = idTokenCred.id
                    val displayName = idTokenCred.displayName ?: email.substringBefore("@")
                    val avatarUrl = idTokenCred.profilePictureUri?.toString().orEmpty()

                    val baseAccount = AccountEntity(
                        email = email,
                        displayName = displayName,
                        avatarUrl = avatarUrl,
                        hasYouTubeScope = keystore.hasAnyStoredToken(email),
                        lastUsedEpochMs = System.currentTimeMillis()
                    )
                    accountDao.upsertAccount(baseAccount)
                    preferences.setActiveAccountEmail(email)

                    requestYouTubeScopes(activityContext, baseAccount.toDomain())
                } else {
                    OAuthFlowOutcome.Error("Loại thông tin xác thực Google không được hỗ trợ.")
                }
            } catch (e: Exception) {
                // On Xiaomi HyperOS / MIUI or when Android SHA-1 isn't linked to Web Client ID, give clear guidance
                OAuthFlowOutcome.Error(
                    "Đăng nhập Google Identity Services thất bại (${e.localizedMessage ?: "chưa khớp SHA-1"}). " +
                        "Hãy kiểm tra Android Client ID đã đăng ký đúng Package + SHA-1 bên dưới, HOẶC dùng nút \"Đăng nhập qua trình duyệt Chrome (OAuth 2.0 PKCE)\" bằng Desktop Client ID (không cần SHA-1)."
                )
            }
        }

        // Path B: No Web Client ID configured yet — still try GIS AuthorizationClient in case Android Client ID is registered!
        return requestYouTubeScopes(activityContext, account = null)
    }

    /**
     * Official Google OAuth 2.0 RFC 8252 Loopback + PKCE via Chrome / System Browser (NO WebView!).
     * Ideal for personal builds, Xiaomi HyperOS / MIUI, and multi-account switching without SHA-1 friction.
     */
    suspend fun signInViaSystemBrowserPkce(activityContext: Activity): OAuthFlowOutcome {
        val clientId = keystore.getGoogleWebClientId()
        val clientSecret = keystore.getGoogleClientSecret()
        if (clientId.isBlank()) {
            return OAuthFlowOutcome.Error(
                "Vui lòng nhập Google OAuth Client ID (loại Desktop app hoặc Web app) ở mục Khóa API & OAuth bên dưới rồi nhấn Lưu trước khi đăng nhập."
            )
        }

        val pkce = generatePkcePair()
        return withContext(Dispatchers.IO) {
            var serverSocket: ServerSocket? = null
            try {
                serverSocket = ServerSocket(0, 2, InetAddress.getByName("127.0.0.1")).apply {
                    soTimeout = 180_000 // Wait up to 3 minutes for user to finish consent in browser
                }
                val port = serverSocket.localPort
                val redirectUri = "http://127.0.0.1:$port"

                val scopes = listOf(
                    "openid",
                    "email",
                    "profile",
                    SCOPE_YOUTUBE_READONLY,
                    SCOPE_YOUTUBE_FORCE_SSL
                ).joinToString(" ")

                val authUrl = Uri.parse("https://accounts.google.com/o/oauth2/v2/auth")
                    .buildUpon()
                    .appendQueryParameter("client_id", clientId)
                    .appendQueryParameter("redirect_uri", redirectUri)
                    .appendQueryParameter("response_type", "code")
                    .appendQueryParameter("scope", scopes)
                    .appendQueryParameter("code_challenge", pkce.codeChallenge)
                    .appendQueryParameter("code_challenge_method", "S256")
                    .appendQueryParameter("state", pkce.state)
                    .appendQueryParameter("access_type", "offline")
                    .appendQueryParameter("prompt", "select_account consent")
                    .build()

                withContext(Dispatchers.Main) {
                    val browserIntent = Intent(Intent.ACTION_VIEW, authUrl).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    activityContext.startActivity(browserIntent)
                }

                // Wait for Google OAuth loopback redirect on 127.0.0.1:<port>
                val clientSocket = serverSocket.accept()
                val rawRequestLine = clientSocket.use { sock ->
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                    val firstLine = reader.readLine().orEmpty()
                    val htmlResponse = """
                        <!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
                        <title>YT Mobile OAuth</title>
                        <style>body{font-family:sans-serif;background:#0b0f19;color:#f8fafc;display:flex;align-items:center;justify-content:center;height:100vh;margin:0;text-align:center;padding:24px;}
                        .card{background:#1e293b;padding:28px;border-radius:16px;max-width:360px;}a{display:inline-block;margin-top:16px;padding:12px 24px;background:#ef4444;color:#fff;text-decoration:none;border-radius:24px;font-weight:bold;}</style>
                        <script>setTimeout(function(){ window.location.href = 'ytmobile://oauth-complete'; }, 350);</script>
                        </head><body><div class="card"><h2>✓ Đăng nhập Google thành công</h2><p>Đang quay lại ứng dụng YT Mobile…</p><a href="ytmobile://oauth-complete">Mở lại YT Mobile</a></div></body></html>
                    """.trimIndent()
                    val bytes = htmlResponse.toByteArray(Charsets.UTF_8)
                    val httpOut = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                    sock.getOutputStream().write(httpOut.toByteArray(Charsets.UTF_8))
                    sock.getOutputStream().write(bytes)
                    sock.getOutputStream().flush()
                    firstLine
                }

                val pathPart = rawRequestLine.split(" ").getOrNull(1).orEmpty()
                val params = parseQueryParams(pathPart.substringAfter("?", ""))
                val returnedError = params["error"]
                if (!returnedError.isNullOrBlank()) {
                    return@withContext OAuthFlowOutcome.Error("Google OAuth trả về lỗi: $returnedError")
                }
                if (params["state"] != pkce.state) {
                    return@withContext OAuthFlowOutcome.Error("Xác thực OAuth state không khớp (bị hủy để bảo vệ tài khoản).")
                }
                val authCode = params["code"]
                    ?: return@withContext OAuthFlowOutcome.Error("Không nhận được mã ủy quyền (authorization code) từ Google.")

                // Exchange authorization code + PKCE verifier directly over HTTPS
                val formBuilder = FormBody.Builder()
                    .add("code", authCode)
                    .add("client_id", clientId)
                    .add("code_verifier", pkce.codeVerifier)
                    .add("redirect_uri", redirectUri)
                    .add("grant_type", "authorization_code")
                if (clientSecret.isNotBlank()) {
                    formBuilder.add("client_secret", clientSecret)
                }

                val tokenReq = Request.Builder()
                    .url("https://oauth2.googleapis.com/token")
                    .post(formBuilder.build())
                    .build()

                val tokenJson = httpClient.newCall(tokenReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val errDesc = runCatching {
                            val obj = JsonParser.parseString(body).asJsonObject
                            obj.get("error_description")?.asString ?: obj.get("error")?.asString
                        }.getOrNull()
                        return@withContext OAuthFlowOutcome.Error(
                            "Đổi token Google thất bại (HTTP ${resp.code}): ${errDesc ?: "Hãy đảm bảo bạn dùng OAuth Client ID loại 'Desktop app' (kèm Client Secret nếu có)."} "
                        )
                    }
                    JsonParser.parseString(body).asJsonObject
                }

                val accessToken = tokenJson.get("access_token")?.asString.orEmpty()
                val refreshToken = tokenJson.get("refresh_token")?.asString
                val expiresInSec = tokenJson.get("expires_in")?.asLong ?: 3500L
                if (accessToken.isBlank()) {
                    return@withContext OAuthFlowOutcome.Error("Google không trả về access_token hợp lệ.")
                }

                val profile = fetchGoogleUserInfo(accessToken)
                val email = profile?.email ?: "google_user_${System.currentTimeMillis()}@gmail.com"
                val displayName = profile?.displayName ?: email.substringBefore("@")
                val avatarUrl = profile?.avatarUrl.orEmpty()

                val expiryEpochMs = System.currentTimeMillis() + (expiresInSec - 90L).coerceAtLeast(300L) * 1000L
                keystore.saveOAuthToken(email, accessToken, expiryEpochMs, refreshToken)

                val entity = AccountEntity(
                    email = email,
                    displayName = displayName,
                    avatarUrl = avatarUrl,
                    hasYouTubeScope = true,
                    lastUsedEpochMs = System.currentTimeMillis()
                )
                accountDao.upsertAccount(entity)
                preferences.setActiveAccountEmail(email)
                OAuthFlowOutcome.Authorized(entity.toDomain())
            } catch (e: SocketTimeoutException) {
                OAuthFlowOutcome.Error("Hết thời gian chờ đăng nhập trình duyệt (3 phút). Vui lòng thử lại.")
            } catch (e: Exception) {
                OAuthFlowOutcome.Error(e.localizedMessage ?: "Đăng nhập qua trình duyệt gặp lỗi kết nối.")
            } finally {
                runCatching { serverSocket?.close() }
            }
        }
    }

    suspend fun requestYouTubeScopes(
        activityContext: Activity,
        account: GoogleUserAccount?
    ): OAuthFlowOutcome {
        return try {
            val authRequest = AuthorizationRequest.builder()
                .setRequestedScopes(
                    listOf(
                        Scope("openid"),
                        Scope("email"),
                        Scope("profile"),
                        Scope(SCOPE_YOUTUBE_READONLY),
                        Scope(SCOPE_YOUTUBE_FORCE_SSL)
                    )
                )
                .build()

            val result: AuthorizationResult = Identity.getAuthorizationClient(activityContext)
                .authorize(authRequest)
                .await()

            if (result.hasResolution()) {
                val pendingIntent = result.pendingIntent
                if (pendingIntent != null) {
                    return OAuthFlowOutcome.NeedsConsentResolution(
                        account = account,
                        intentSender = pendingIntent.intentSender
                    )
                }
            }

            persistAuthorizationResult(account, result)
        } catch (e: Exception) {
            val rawMsg = e.localizedMessage.orEmpty()
            val friendly = if (keystore.getGoogleWebClientId().isBlank()) {
                "Chưa có OAuth Client ID cho ứng dụng này trên Google Cloud Console ($rawMsg). " +
                    "Nhấn sao chép Package & SHA-1 bên dưới để tạo Android Client ID, HOẶC tạo Desktop Client ID (1 bước, không cần SHA-1) và dán vào ô OAuth Client ID."
            } else {
                "Không thể cấp quyền OAuth YouTube: $rawMsg"
            }
            OAuthFlowOutcome.Error(friendly)
        }
    }

    suspend fun handleConsentResult(
        activityContext: Activity,
        account: GoogleUserAccount?,
        data: Intent?
    ): OAuthFlowOutcome {
        if (data == null) {
            return OAuthFlowOutcome.Error("Bạn đã từ chối cấp quyền OAuth YouTube.")
        }
        return try {
            val result = Identity.getAuthorizationClient(activityContext)
                .getAuthorizationResultFromIntent(data)
            persistAuthorizationResult(account, result)
        } catch (e: Exception) {
            OAuthFlowOutcome.Error(e.localizedMessage ?: "Xác nhận quyền OAuth thất bại.")
        }
    }

    private suspend fun persistAuthorizationResult(
        account: GoogleUserAccount?,
        result: AuthorizationResult
    ): OAuthFlowOutcome {
        val accessToken = result.accessToken
        if (accessToken.isNullOrBlank()) {
            return OAuthFlowOutcome.Error("Google Identity Services không trả về Access Token hợp lệ.")
        }

        val resolvedAccount = account ?: withContext(Dispatchers.IO) {
            fetchGoogleUserInfo(accessToken)
        } ?: return OAuthFlowOutcome.Error("Không thể đọc thông tin tài khoản Google từ Access Token.")

        val expiryEpochMs = System.currentTimeMillis() + 55L * 60L * 1000L
        keystore.saveOAuthToken(resolvedAccount.email, accessToken, expiryEpochMs)

        val updated = AccountEntity(
            email = resolvedAccount.email,
            displayName = resolvedAccount.displayName,
            avatarUrl = resolvedAccount.avatarUrl,
            channelId = resolvedAccount.channelId,
            channelHandle = resolvedAccount.channelHandle,
            hasYouTubeScope = true,
            lastUsedEpochMs = System.currentTimeMillis()
        )
        accountDao.upsertAccount(updated)
        preferences.setActiveAccountEmail(resolvedAccount.email)
        return OAuthFlowOutcome.Authorized(updated.toDomain())
    }

    private fun fetchGoogleUserInfo(accessToken: String): GoogleUserAccount? {
        return runCatching {
            val req = Request.Builder()
                .url("https://openidconnect.googleapis.com/v1/userinfo")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val obj = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                val email = obj.get("email")?.asString ?: return@runCatching null
                val name = obj.get("name")?.asString ?: email.substringBefore("@")
                val pic = obj.get("picture")?.asString.orEmpty()
                GoogleUserAccount(
                    email = email,
                    displayName = name,
                    avatarUrl = pic,
                    hasYouTubeScope = true
                )
            }
        }.getOrNull()
    }

    suspend fun updateAccountChannelInfo(email: String, channelId: String?, handle: String?, avatarUrl: String?) {
        val existing = accountDao.getAllAccounts().firstOrNull { it.email.equals(email, ignoreCase = true) }
            ?: return
        accountDao.upsertAccount(
            existing.copy(
                channelId = channelId ?: existing.channelId,
                channelHandle = handle ?: existing.channelHandle,
                avatarUrl = if (!avatarUrl.isNullOrBlank()) avatarUrl else existing.avatarUrl
            )
        )
    }

    suspend fun switchAccount(email: String) {
        val existing = accountDao.getAllAccounts().firstOrNull { it.email.equals(email, ignoreCase = true) }
            ?: return
        accountDao.upsertAccount(existing.copy(lastUsedEpochMs = System.currentTimeMillis()))
        preferences.setActiveAccountEmail(existing.email)
    }

    suspend fun signOutAccount(email: String) {
        keystore.clearOAuthToken(email)
        accountDao.deleteAccount(email)
        val remaining = accountDao.getAllAccounts()
        if (remaining.isEmpty()) {
            runCatching { credentialManager.clearCredentialState(ClearCredentialStateRequest()) }
            preferences.setActiveAccountEmail(null)
        } else {
            preferences.setActiveAccountEmail(remaining.first().email)
        }
    }

    /**
     * Returns a valid OAuth 2.0 Bearer token, automatically refreshing via Android Keystore's
     * encrypted refresh_token when the short-lived access token expires.
     */
    suspend fun getActiveBearerToken(): String? {
        val active = activeAccountFlow.first() ?: return null
        keystore.getValidOAuthToken(active.email)?.let { return it }

        val refreshToken = keystore.getOAuthRefreshToken(active.email) ?: return null
        val clientId = keystore.getGoogleWebClientId()
        if (clientId.isBlank()) return null

        return withContext(Dispatchers.IO) {
            runCatching {
                val formBuilder = FormBody.Builder()
                    .add("client_id", clientId)
                    .add("refresh_token", refreshToken)
                    .add("grant_type", "refresh_token")
                val secret = keystore.getGoogleClientSecret()
                if (secret.isNotBlank()) formBuilder.add("client_secret", secret)

                val req = Request.Builder()
                    .url("https://oauth2.googleapis.com/token")
                    .post(formBuilder.build())
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val obj = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                    val newAccess = obj.get("access_token")?.asString ?: return@runCatching null
                    val expiresIn = obj.get("expires_in")?.asLong ?: 3500L
                    val expMs = System.currentTimeMillis() + (expiresIn - 90L).coerceAtLeast(300L) * 1000L
                    keystore.saveOAuthToken(active.email, newAccess, expMs, refreshToken)
                    newAccess
                }
            }.getOrNull()
        }
    }

    private fun AccountEntity.toDomain() = GoogleUserAccount(
        email = email,
        displayName = displayName,
        avatarUrl = avatarUrl,
        channelId = channelId,
        channelHandle = channelHandle,
        hasYouTubeScope = hasYouTubeScope && keystore.hasAnyStoredToken(email),
        lastUsedEpochMs = lastUsedEpochMs
    )

    companion object {
        const val SCOPE_YOUTUBE_READONLY = "https://www.googleapis.com/auth/youtube.readonly"
        const val SCOPE_YOUTUBE_FORCE_SSL = "https://www.googleapis.com/auth/youtube.force-ssl"

        fun generatePkcePair(): PkcePair {
            val sr = SecureRandom()
            val verifierBytes = ByteArray(48).also { sr.nextBytes(it) }
            val verifier = base64UrlNoPad(verifierBytes)
            val challengeBytes = MessageDigest.getInstance("SHA-256")
                .digest(verifier.toByteArray(Charsets.US_ASCII))
            val challenge = base64UrlNoPad(challengeBytes)
            val stateBytes = ByteArray(16).also { sr.nextBytes(it) }
            val state = base64UrlNoPad(stateBytes)
            return PkcePair(verifier, challenge, state)
        }

        fun base64UrlNoPad(bytes: ByteArray): String =
            Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

        fun parseQueryParams(query: String): Map<String, String> {
            if (query.isBlank()) return emptyMap()
            return query.split("&").mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) null
                else URLDecoder.decode(pair.substring(0, idx), "UTF-8") to
                    URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            }.toMap()
        }
    }
}
