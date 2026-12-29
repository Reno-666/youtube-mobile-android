package com.youtubemobile.app.ui.screens.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.youtubemobile.app.R
import com.youtubemobile.app.data.auth.GoogleAuthManager
import com.youtubemobile.app.data.auth.OAuthFlowOutcome
import com.youtubemobile.app.data.local.AppPreferencesDataStore
import com.youtubemobile.app.data.security.KeystoreCryptoManager
import com.youtubemobile.app.domain.model.AppLanguage
import com.youtubemobile.app.domain.model.AppSettings
import com.youtubemobile.app.domain.model.GoogleUserAccount
import com.youtubemobile.app.domain.model.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsAndAuthViewModel @Inject constructor(
    val authManager: GoogleAuthManager,
    private val preferences: AppPreferencesDataStore,
    private val keystore: KeystoreCryptoManager
) : ViewModel() {

    val settingsFlow = preferences.settingsFlow
    val accountsFlow = authManager.accountsFlow
    val activeAccountFlow = authManager.activeAccountFlow

    fun currentApiKey(): String = keystore.getYouTubeApiKey()
    fun currentWebClientId(): String = keystore.getGoogleWebClientId()
    fun currentClientSecret(): String = keystore.getGoogleClientSecret()
    fun appPackageName(): String = authManager.getAppPackageName()
    fun appSigningSha1(): String = authManager.getRuntimeSigningSha1()

    fun saveCredentials(apiKey: String, clientId: String, clientSecret: String, regionCode: String) {
        keystore.saveYouTubeApiKey(apiKey)
        keystore.saveGoogleWebClientId(clientId)
        keystore.saveGoogleClientSecret(clientSecret)
        viewModelScope.launch {
            preferences.setRegionCode(regionCode)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferences.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { preferences.setDynamicColor(enabled) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { preferences.setLanguage(language) }
    }

    fun setAutoplayNext(enabled: Boolean) {
        viewModelScope.launch { preferences.setAutoplayNext(enabled) }
    }

    fun setBackgroundPlay(enabled: Boolean) {
        viewModelScope.launch { preferences.setBackgroundPlayForOpenStreams(enabled) }
    }

    fun switchAccount(email: String) {
        viewModelScope.launch { authManager.switchAccount(email) }
    }

    fun signOut(email: String) {
        viewModelScope.launch { authManager.signOutAccount(email) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountAndSettingsSheet(
    onDismiss: () -> Unit,
    onCredentialsUpdated: () -> Unit,
    viewModel: SettingsAndAuthViewModel = hiltViewModel()
) {
    val settings by viewModel.settingsFlow.collectAsStateWithLifecycle(initialValue = AppSettings())
    val accounts by viewModel.accountsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val activeAccount by viewModel.activeAccountFlow.collectAsStateWithLifecycle(initialValue = null)

    val context = LocalContext.current
    val activity = context as? Activity
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val packageName = remember { viewModel.appPackageName() }
    val signingSha1 = remember { viewModel.appSigningSha1() }

    var apiKeyInput by remember { mutableStateOf(viewModel.currentApiKey()) }
    var clientIdInput by remember { mutableStateOf(viewModel.currentWebClientId()) }
    var clientSecretInput by remember { mutableStateOf(viewModel.currentClientSecret()) }
    var regionInput by remember(settings.regionCode) { mutableStateOf(settings.regionCode) }
    var showSecretsPlain by remember { mutableStateOf(false) }
    var isSigningIn by remember { mutableStateOf(false) }
    var authStatusMessage by remember { mutableStateOf<String?>(null) }
    var pendingConsentAccount by remember { mutableStateOf<GoogleUserAccount?>(null) }

    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        if (activity != null) {
            scope.launch {
                isSigningIn = true
                when (val outcome = viewModel.authManager.handleConsentResult(activity, pendingConsentAccount, res.data)) {
                    is OAuthFlowOutcome.Authorized -> {
                        authStatusMessage = "Đã đăng nhập và cấp quyền YouTube cho ${outcome.account.email}"
                        onCredentialsUpdated()
                    }
                    is OAuthFlowOutcome.Error -> authStatusMessage = outcome.message
                    else -> Unit
                }
                isSigningIn = false
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineSmall
            )

            // 1. Multi-Account Google OAuth 2.0 Section
            Text(
                text = "Tài khoản Google (OAuth 2.0 & Google Identity Services)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            accounts.forEach { acc ->
                val isCurrent = acc.email.equals(activeAccount?.email, ignoreCase = true)
                Surface(
                    onClick = { viewModel.switchAccount(acc.email) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (isCurrent) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (acc.avatarUrl.isNotBlank()) {
                            AsyncImage(
                                model = acc.avatarUrl,
                                contentDescription = acc.displayName,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(acc.displayName, fontWeight = FontWeight.Bold)
                            Text(acc.email, style = MaterialTheme.typography.labelSmall)
                        }
                        if (isCurrent) {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = "Active account",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(
                            onClick = { viewModel.signOut(acc.email) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Logout,
                                contentDescription = stringResource(R.string.action_sign_out)
                            )
                        }
                    }
                }
            }

            // Primary recommended OAuth button: Official System Browser PKCE (works on Xiaomi/HyperOS & all devices with Desktop Client ID — NO SHA-1 needed!)
            Button(
                onClick = {
                    if (activity == null || isSigningIn) return@Button
                    // Save any edits user typed into fields before launching OAuth
                    viewModel.saveCredentials(apiKeyInput, clientIdInput, clientSecretInput, regionInput)
                    scope.launch {
                        isSigningIn = true
                        authStatusMessage = "Đang mở trình duyệt Chrome để đăng nhập Google OAuth 2.0…"
                        when (val outcome = viewModel.authManager.signInViaSystemBrowserPkce(activity)) {
                            is OAuthFlowOutcome.Authorized -> {
                                authStatusMessage = "Đăng nhập thành công: ${outcome.account.email}"
                                onCredentialsUpdated()
                            }
                            is OAuthFlowOutcome.Error -> authStatusMessage = outcome.message
                            else -> Unit
                        }
                        isSigningIn = false
                    }
                },
                enabled = !isSigningIn,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isSigningIn) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Language, contentDescription = null)
                }
                Spacer(Modifier.width(8.dp))
                Text("Đăng nhập qua Chrome (OAuth 2.0 PKCE — Không cần SHA-1)")
            }

            // Secondary button: Google Identity Services (CredentialManager + AuthorizationClient)
            FilledTonalButton(
                onClick = {
                    if (activity == null || isSigningIn) return@FilledTonalButton
                    viewModel.saveCredentials(apiKeyInput, clientIdInput, clientSecretInput, regionInput)
                    scope.launch {
                        isSigningIn = true
                        when (val outcome = viewModel.authManager.signInWithGoogle(activity, addNewAccount = accounts.isNotEmpty())) {
                            is OAuthFlowOutcome.Authorized -> {
                                authStatusMessage = "Đã xác thực tài khoản ${outcome.account.email}"
                                onCredentialsUpdated()
                            }
                            is OAuthFlowOutcome.NeedsConsentResolution -> {
                                pendingConsentAccount = outcome.account
                                consentLauncher.launch(
                                    IntentSenderRequest.Builder(outcome.intentSender).build()
                                )
                            }
                            is OAuthFlowOutcome.Error -> authStatusMessage = outcome.message
                        }
                        isSigningIn = false
                    }
                },
                enabled = !isSigningIn,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.PersonAdd, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Đăng nhập nhanh (Google Identity Services)")
            }

            authStatusMessage?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            HorizontalDivider()

            // 2. Android Keystore Encrypted API Key & OAuth Client ID / Secret
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = "Khóa API & OAuth (Mã hóa phần cứng Android Keystore)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            OutlinedTextField(
                value = apiKeyInput,
                onValueChange = { apiKeyInput = it },
                label = { Text(stringResource(R.string.settings_api_key_label)) },
                singleLine = true,
                visualTransformation = if (showSecretsPlain) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showSecretsPlain = !showSecretsPlain }) {
                        Icon(
                            if (showSecretsPlain) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = "Toggle key visibility"
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = clientIdInput,
                onValueChange = { clientIdInput = it },
                label = { Text("Google OAuth Client ID (Desktop app hoặc Web app)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = clientSecretInput,
                onValueChange = { clientSecretInput = it },
                label = { Text("OAuth Client Secret (chỉ dùng cho Desktop Client PKCE)") },
                singleLine = true,
                visualTransformation = if (showSecretsPlain) VisualTransformation.None else PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = regionInput,
                onValueChange = { regionInput = it },
                label = { Text(stringResource(R.string.settings_region_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        viewModel.saveCredentials(apiKeyInput, clientIdInput, clientSecretInput, regionInput)
                        authStatusMessage = "Đã mã hóa và lưu vào Android Keystore — tự động tải lại dữ liệu!"
                        onCredentialsUpdated()
                    }
                ) {
                    Text(stringResource(R.string.action_save))
                }
                OutlinedButton(
                    onClick = {
                        val url = Uri.parse("https://console.cloud.google.com/apis/credentials")
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url)) }
                    }
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Mở Google Cloud")
                }
            }

            // Live Runtime Package Name & SHA-1 Copy Card (eliminates guesswork when registering Android OAuth Client!)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Thông tin chữ ký APK thực tế (dành cho Google Cloud Console):",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Package: $packageName",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(packageName))
                                authStatusMessage = "Đã sao chép Package Name: $packageName"
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy Package Name", modifier = Modifier.size(18.dp))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "SHA-1: $signingSha1",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(signingSha1))
                                authStatusMessage = "Đã sao chép mã SHA-1."
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy SHA-1", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            HorizontalDivider()

            // 3. Appearance: Dark / Light / System + Dynamic Color + Language (VI / EN)
            Text(
                text = stringResource(R.string.settings_theme),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.themeMode == ThemeMode.DARK,
                    onClick = { viewModel.setThemeMode(ThemeMode.DARK) },
                    label = { Text(stringResource(R.string.settings_theme_dark)) }
                )
                FilterChip(
                    selected = settings.themeMode == ThemeMode.LIGHT,
                    onClick = { viewModel.setThemeMode(ThemeMode.LIGHT) },
                    label = { Text(stringResource(R.string.settings_theme_light)) }
                )
                FilterChip(
                    selected = settings.themeMode == ThemeMode.SYSTEM,
                    onClick = { viewModel.setThemeMode(ThemeMode.SYSTEM) },
                    label = { Text(stringResource(R.string.settings_theme_system)) }
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.settings_dynamic_color),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = settings.dynamicColor,
                    onCheckedChange = viewModel::setDynamicColor
                )
            }

            Text(
                text = stringResource(R.string.settings_language),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppLanguage.entries.forEach { lang ->
                    FilterChip(
                        selected = settings.language == lang,
                        onClick = { viewModel.setLanguage(lang) },
                        label = { Text(lang.label) }
                    )
                }
            }

            HorizontalDivider()

            // 4. Playback & Background MediaSession toggles
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.player_autoplay_next),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = settings.autoplayNext,
                    onCheckedChange = viewModel::setAutoplayNext
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${stringResource(R.string.player_background_play)} (Media3 Open Streams)",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = settings.backgroundPlayForOpenStreams,
                    onCheckedChange = viewModel::setBackgroundPlay
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}
