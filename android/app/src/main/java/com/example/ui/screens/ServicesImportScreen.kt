package com.example.ui.screens

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.model.UserSession
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.HairlineWhite
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.qwstursGlassSurface

private enum class ServicePortal(
    val title: String,
    val subtitle: String,
    val startUrl: String,
    val accentColor: Color,
    val icon: ImageVector
) {
    SOUNDCLOUD(
        title = "SoundCloud",
        subtitle = "Войдите, откройте свой плейлист или лайки и нажмите импорт",
        startUrl = "https://soundcloud.com/signin",
        accentColor = Color(0xFFFF5500),
        icon = Icons.Rounded.GraphicEq
    ),
    SPOTIFY(
        title = "Spotify",
        subtitle = "Войдите в Spotify Web, откройте плейлист и перенесите по порядку",
        startUrl = "https://open.spotify.com/",
        accentColor = Color(0xFF1DB954),
        icon = Icons.Rounded.MusicNote
    ),
    YOUTUBE_MUSIC(
        title = "YouTube Music",
        subtitle = "Откройте любой плейлист YouTube Music и импортируйте 1 → 2 → 3",
        startUrl = "https://music.youtube.com/",
        accentColor = Color(0xFFFF3B30),
        icon = Icons.Rounded.PlayCircle
    ),
    DEEZER(
        title = "Deezer",
        subtitle = "Откройте плейлист или альбом Deezer для переноса без потерь порядка",
        startUrl = "https://www.deezer.com/",
        accentColor = Color(0xFFA238FF),
        icon = Icons.Rounded.MusicNote
    )
}

@Composable
fun ServicesImportScreen(
    session: UserSession,
    isImporting: Boolean,
    importStatusMessage: String?,
    importError: String?,
    onBack: () -> Unit,
    onConnectYandex: () -> Unit,
    onSyncYandex: () -> Unit,
    onImportFromUrl: (String) -> Unit,
    onImportFromJson: (String) -> Unit = {}
) {
    val importContext = androidx.compose.ui.platform.LocalContext.current
    val jsonFileLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val raw = runCatching {
                importContext.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (!raw.isNullOrBlank()) {
                onImportFromJson(raw)
            }
        }
    }
    var activePortal by remember { mutableStateOf<ServicePortal?>(null) }
    var pastedUrl by remember { mutableStateOf("") }

    BackHandler {
        if (activePortal != null) {
            activePortal = null
        } else {
            onBack()
        }
    }

    if (activePortal != null) {
        ServiceWebBrowserOverlay(
            portal = activePortal!!,
            isImporting = isImporting,
            onClose = { activePortal = null },
            onImportCurrentUrl = { url ->
                onImportFromUrl(url)
                activePortal = null
            }
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("services_import_back")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Назад",
                    tint = TextPrimary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Сервисы и импорт",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary
                )
                Text(
                    text = "Точный перенос плейлистов по порядку 1 → 2 → 3",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // 1. Direct URL Importer Card
            item(key = "url_importer_card") {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .qwstursGlassSurface(
                            shape = RoundedCornerShape(22.dp),
                            elevated = true,
                            accentTint = MaterialTheme.colorScheme.primary
                        )
                        .padding(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Быстрый импорт по ссылке",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                    }
                    Text(
                        text = "Вставьте ссылку на плейлист или альбом из Spotify, SoundCloud, YouTube Music, Deezer или Яндекс Музыки — треки загрузятся строго в оригинальной очерёдности.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = pastedUrl,
                        onValueChange = { pastedUrl = it },
                        placeholder = { Text("https://open.spotify.com/playlist/...", color = TextMuted) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("services_url_input")
                    )

                    if (!importStatusMessage.isNullOrBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = SuccessGreen,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = importStatusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = SuccessGreen
                            )
                        }
                    }

                    if (!importError.isNullOrBlank()) {
                        Text(
                            text = importError,
                            style = MaterialTheme.typography.bodySmall,
                            color = ErrorRed
                        )
                    }

                    Button(
                        onClick = {
                            if (pastedUrl.isNotBlank()) {
                                onImportFromUrl(pastedUrl)
                            }
                        },
                        enabled = pastedUrl.isNotBlank() && !isImporting,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("services_import_url_button")
                    ) {
                        if (isImporting) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Импортируем по порядку…")
                        } else {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Импортировать по порядку", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    OutlinedButton(
                        onClick = { jsonFileLauncher.launch(arrayOf("application/json", "text/*", "*/*")) },
                        enabled = !isImporting,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        Text("Импорт из файла (.qwsturs.json)")
                    }
                }
            }

            // 2. Yandex Music Official Connection Card
            item(key = "yandex_service_card") {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .qwstursGlassSurface(
                            shape = RoundedCornerShape(20.dp),
                            accentTint = Color(0xFFFFCC00)
                        )
                        .padding(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFFFFCC00).copy(alpha = 0.2f))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDone,
                                contentDescription = null,
                                tint = Color(0xFFFFCC00),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Яндекс Музыка",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = if (session.isYandexConnected) {
                                    "Подключено: ${session.displayName ?: session.login ?: "Аккаунт"}"
                                } else {
                                    "Синхронизация «Мне нравится» и всех плейлистов 1 → 2 → 3"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (session.isYandexConnected) {
                            Button(
                                onClick = onSyncYandex,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Обновить порядок")
                            }
                        } else {
                            Button(
                                onClick = onConnectYandex,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Войти в Яндекс")
                            }
                        }
                    }
                }
            }

            // 3. Built-in WebView Sign-In & Browse Portals for SoundCloud, Spotify, YouTube Music, Deezer
            item(key = "portals_header") {
                Text(
                    text = "Вход и выбор плейлиста внутри приложения",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            ServicePortal.entries.forEach { portal ->
                item(key = "portal_${portal.name}") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .qwstursGlassSurface(
                                shape = RoundedCornerShape(18.dp),
                                accentTint = portal.accentColor
                            )
                            .clickable { activePortal = portal }
                            .padding(14.dp)
                            .testTag("service_portal_${portal.name}")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(portal.accentColor.copy(alpha = 0.22f))
                                .border(1.dp, portal.accentColor.copy(alpha = 0.45f), RoundedCornerShape(13.dp))
                        ) {
                            Icon(
                                imageVector = portal.icon,
                                contentDescription = null,
                                tint = portal.accentColor,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = portal.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = portal.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = { activePortal = portal },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, portal.accentColor.copy(alpha = 0.55f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("Войти", color = portal.accentColor, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ServiceWebBrowserOverlay(
    portal: ServicePortal,
    isImporting: Boolean,
    onClose: () -> Unit,
    onImportCurrentUrl: (String) -> Unit
) {
    var currentUrl by remember(portal) { mutableStateOf(portal.startUrl) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Закрыть",
                    tint = TextPrimary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = portal.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Text(
                    text = currentUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString =
                            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val next = request?.url?.toString()
                                if (!next.isNullOrBlank()) {
                                    currentUrl = next
                                }
                                return false
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (!url.isNullOrBlank()) {
                                    currentUrl = url
                                }
                            }
                        }
                        loadUrl(portal.startUrl)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Bottom floating one-tap Import Current Page bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .qwstursGlassSurface(RoundedCornerShape(18.dp), elevated = true, accentTint = portal.accentColor)
                .padding(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Откройте плейлист или лайки",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary
                )
                Text(
                    text = "И нажмите кнопку для переноса 1 → 2 → 3",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            Button(
                onClick = { onImportCurrentUrl(currentUrl) },
                enabled = !isImporting,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("webview_import_current_page")
            ) {
                Text("Импорт", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
