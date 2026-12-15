package com.example.ui.screens

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.data.network.YandexMusicClient
import com.example.ui.theme.ErrorContainerDark
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.GraphiteBg
import com.example.ui.theme.GraphiteSurface
import com.example.ui.theme.GraphiteSurfaceElevated
import com.example.ui.theme.HairlineWhite
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.AuthUiState

@Composable
fun AuthScreen(
    authState: AuthUiState,
    onOpenYandexWebView: () -> Unit,
    onCloseYandexWebView: () -> Unit,
    onSubmitToken: (String) -> Unit,
    onContinueGuest: () -> Unit,
    isModalFlow: Boolean = false,
    onDismissModal: (() -> Unit)? = null
) {
    if (authState.showWebView) {
        YandexOAuthWebViewScreen(
            onTokenCaptured = { token -> onSubmitToken(token) },
            onClose = onCloseYandexWebView
        )
        return
    }

    if (isModalFlow && onDismissModal != null) {
        BackHandler { onDismissModal() }
    }

    var showManualToken by remember { mutableStateOf(false) }
    var manualTokenInput by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(GraphiteBg)
    ) {
        // Atmospheric dark editorial header artwork fading smoothly into graphite
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(310.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_auth_backdrop_1797079174341),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                GraphiteBg.copy(alpha = 0.25f),
                                GraphiteBg.copy(alpha = 0.72f),
                                GraphiteBg
                            )
                        )
                    )
            )
        }

        if (isModalFlow && onDismissModal != null) {
            IconButton(
                onClick = onDismissModal,
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(12.dp)
                    .align(Alignment.TopEnd)
                    .size(48.dp)
                    .testTag("auth_modal_close")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_close),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp)
        ) {
            Column(
                modifier = Modifier.widthIn(max = 460.dp)
            ) {
                Spacer(modifier = Modifier.height(140.dp))

                // Brand mark with custom qwsturs music avatar
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_qwsturs_avatar_1797080033145),
                        contentDescription = stringResource(R.string.app_name),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, HairlineWhite, RoundedCornerShape(14.dp))
                    )
                    Text(
                        text = stringResource(R.string.auth_title),
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = if (isModalFlow) {
                        "Подключите Яндекс, чтобы синхронизировать «Мне нравится» и все ваши плейлисты."
                    } else {
                        stringResource(R.string.auth_subtitle)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextSecondary
                )

                Spacer(modifier = Modifier.height(28.dp))

                if (authState.error != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(ErrorContainerDark)
                            .border(1.dp, ErrorRed.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                            .padding(14.dp)
                    ) {
                        Text(
                            text = authState.error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = ErrorRed
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }

                // Primary CTA: Yandex OAuth WebView
                Button(
                    onClick = onOpenYandexWebView,
                    enabled = !authState.isValidatingToken,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("auth_yandex_button")
                ) {
                    if (authState.isValidatingToken) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Проверяем аккаунт…", style = MaterialTheme.typography.labelLarge)
                    } else {
                        Text(
                            text = stringResource(R.string.auth_yandex_button),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                if (!isModalFlow) {
                    Spacer(modifier = Modifier.height(12.dp))

                    // Secondary CTA: Full Guest Mode without Yandex
                    OutlinedButton(
                        onClick = onContinueGuest,
                        enabled = !authState.isValidatingToken,
                        shape = RoundedCornerShape(16.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, HairlineWhite),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = GraphiteSurface,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("auth_guest_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Headphones,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.auth_guest_button),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = "Без Яндекса сразу доступны поиск, стриминг, офлайн-кэш, свои плейлисты и тексты песен. Аккаунт можно привязать позже в Настройках.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Expandable manual OAuth token entry
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(GraphiteSurface)
                        .border(1.dp, HairlineWhite, RoundedCornerShape(16.dp))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showManualToken = !showManualToken }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("auth_manual_token_toggle")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.auth_manual_token_toggle),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (showManualToken) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = TextSecondary
                        )
                    }

                    AnimatedVisibility(visible = showManualToken) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                        ) {
                            OutlinedTextField(
                                value = manualTokenInput,
                                onValueChange = { manualTokenInput = it },
                                placeholder = {
                                    Text(
                                        text = stringResource(R.string.auth_token_hint),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextMuted
                                    )
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = GraphiteSurfaceElevated,
                                    unfocusedContainerColor = GraphiteSurfaceElevated,
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = HairlineWhite
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("auth_token_input")
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = { onSubmitToken(manualTokenInput) },
                                enabled = manualTokenInput.trim().length >= 16 && !authState.isValidatingToken,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("auth_token_submit")
                            ) {
                                Text(
                                    text = stringResource(R.string.auth_token_submit),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YandexOAuthWebViewScreen(
    onTokenCaptured: (String) -> Unit,
    onClose: () -> Unit
) {
    BackHandler { onClose() }

    var isLoadingPage by remember { mutableStateOf(true) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GraphiteBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .background(GraphiteSurface)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("oauth_webview_close")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_close),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Вход через Яндекс",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "oauth.yandex.ru",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            if (isLoadingPage) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(end = 12.dp)
                        .size(20.dp),
                    strokeWidth = 2.dp
                )
            }
        }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    CookieManager.getInstance().setAcceptCookie(true)

                    webViewClient = object : WebViewClient() {
                        private fun checkForToken(url: String?): Boolean {
                            if (url.isNullOrBlank()) return false
                            val token = extractAccessTokenFromUrl(url)
                            if (token != null) {
                                onTokenCaptured(token)
                                return true
                            }
                            return false
                        }

                        private fun isAllowedYandexHost(url: String?): Boolean {
                            val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
                            if (uri.scheme != "https") return false
                            val host = uri.host?.lowercase() ?: return false
                            return host == "yandex.ru" ||
                                host.endsWith(".yandex.ru") ||
                                host == "yandex.com" ||
                                host.endsWith(".yandex.com") ||
                                host == "ya.ru" ||
                                host.endsWith(".ya.ru")
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val targetUrl = request?.url?.toString()
                            if (checkForToken(targetUrl)) return true
                            return !isAllowedYandexHost(targetUrl)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            isLoadingPage = false
                            checkForToken(url)
                        }
                    }

                    loadUrl(YandexMusicClient.OAUTH_WEB_URL)
                }
            }
        )
    }
}

private fun extractAccessTokenFromUrl(url: String): String? {
    val fragment = url.substringAfter("#", missingDelimiterValue = "")
    if (fragment.isNotBlank()) {
        val params = fragment.split("&")
        for (pair in params) {
            val idx = pair.indexOf('=')
            if (idx > 0 && pair.substring(0, idx) == "access_token") {
                return Uri.decode(pair.substring(idx + 1)).takeIf { it.isNotBlank() }
            }
        }
    }
    return runCatching {
        Uri.parse(url).getQueryParameter("access_token")?.takeIf { it.isNotBlank() }
    }.getOrNull()
}
