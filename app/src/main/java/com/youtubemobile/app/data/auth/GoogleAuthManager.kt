package com.youtubemobile.app.data.auth

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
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
import com.youtubemobile.app.data.local.AccountDao
import com.youtubemobile.app.data.local.AccountEntity
import com.youtubemobile.app.data.local.AppPreferencesDataStore
import com.youtubemobile.app.data.security.KeystoreCryptoManager
import com.youtubemobile.app.domain.model.GoogleUserAccount
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

sealed class OAuthFlowOutcome {
    data class Authorized(val account: GoogleUserAccount) : OAuthFlowOutcome()
    data class NeedsConsentResolution(
        val account: GoogleUserAccount,
        val intentSender: IntentSender
    ) : OAuthFlowOutcome()
    data class Error(val message: String) : OAuthFlowOutcome()
}

/**
 * Complete Google Sign-In & OAuth 2.0 Manager:
 * 1. Uses Android CredentialManager + GoogleIdTokenCredential for passwordless Google account selection.
 * 2. Uses Google Identity Services AuthorizationClient for official YouTube OAuth 2.0 scopes.
 * 3. Supports multiple accounts, seamless account switching, sign-out, and Android Keystore AES-256-GCM token storage.
 */
@Singleton
class GoogleAuthManager @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val accountDao: AccountDao,
    private val preferences: AppPreferencesDataStore,
    private val keystore: KeystoreCryptoManager
) {
    private val credentialManager: CredentialManager = CredentialManager.create(appContext)

    val accountsFlow: Flow<List<GoogleUserAccount>> = accountDao.observeAccounts().map { list ->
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

    suspend fun signInWithGoogle(activityContext: Activity, addNewAccount: Boolean = false): OAuthFlowOutcome {
        val webClientId = keystore.getGoogleWebClientId()
        if (webClientId.isBlank()) {
            return OAuthFlowOutcome.Error(
                "Chưa cấu hình Google OAuth 2.0 Web Client ID. Vui lòng nhập Web Client ID trong mục Cài đặt -> Khóa API & OAuth (xem hướng dẫn Google Cloud Console)."
            )
        }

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
                    hasYouTubeScope = keystore.getValidOAuthToken(email) != null,
                    lastUsedEpochMs = System.currentTimeMillis()
                )
                accountDao.upsertAccount(baseAccount)
                preferences.setActiveAccountEmail(email)

                requestYouTubeScopes(activityContext, baseAccount.toDomain())
            } else {
                OAuthFlowOutcome.Error("Loại thông tin xác thực Google không được hỗ trợ.")
            }
        } catch (e: Exception) {
            OAuthFlowOutcome.Error(
                e.localizedMessage ?: "Đăng nhập Google bị hủy hoặc chưa cấu hình SHA-1 trên Google Cloud Console."
            )
        }
    }

    suspend fun requestYouTubeScopes(
        activityContext: Activity,
        account: GoogleUserAccount
    ): OAuthFlowOutcome {
        return try {
            val authRequest = AuthorizationRequest.builder()
                .setRequestedScopes(
                    listOf(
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
            OAuthFlowOutcome.Error(
                e.localizedMessage ?: "Không thể yêu cầu quyền truy cập OAuth 2.0 YouTube."
            )
        }
    }

    suspend fun handleConsentResult(
        activityContext: Activity,
        account: GoogleUserAccount,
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
        account: GoogleUserAccount,
        result: AuthorizationResult
    ): OAuthFlowOutcome {
        val accessToken = result.accessToken
        if (accessToken.isNullOrBlank()) {
            return OAuthFlowOutcome.Error("Google Identity Services không trả về Access Token hợp lệ.")
        }
        // Standard Google OAuth access token lifetime (~55 minutes safe window)
        val expiryEpochMs = System.currentTimeMillis() + 55L * 60L * 1000L
        keystore.saveOAuthToken(account.email, accessToken, expiryEpochMs)

        val updated = AccountEntity(
            email = account.email,
            displayName = account.displayName,
            avatarUrl = account.avatarUrl,
            channelId = account.channelId,
            channelHandle = account.channelHandle,
            hasYouTubeScope = true,
            lastUsedEpochMs = System.currentTimeMillis()
        )
        accountDao.upsertAccount(updated)
        preferences.setActiveAccountEmail(account.email)
        return OAuthFlowOutcome.Authorized(updated.toDomain())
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

    suspend fun getActiveBearerToken(): String? {
        val active = activeAccountFlow.first() ?: return null
        return keystore.getValidOAuthToken(active.email)
    }

    private fun AccountEntity.toDomain() = GoogleUserAccount(
        email = email,
        displayName = displayName,
        avatarUrl = avatarUrl,
        channelId = channelId,
        channelHandle = channelHandle,
        hasYouTubeScope = hasYouTubeScope && keystore.getValidOAuthToken(email) != null,
        lastUsedEpochMs = lastUsedEpochMs
    )

    companion object {
        const val SCOPE_YOUTUBE_READONLY = "https://www.googleapis.com/auth/youtube.readonly"
        const val SCOPE_YOUTUBE_FORCE_SSL = "https://www.googleapis.com/auth/youtube.force-ssl"
    }
}
