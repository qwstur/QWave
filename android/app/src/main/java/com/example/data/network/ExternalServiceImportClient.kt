package com.example.data.network

import com.example.data.model.Playlist
import com.example.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

data class ImportedPlaylistResult(
    val playlist: Playlist,
    val tracks: List<Track>,
    val serviceName: String
)

/**
 * Multi-service ordered playlist / album / track importer supporting:
 * - Spotify (open.spotify.com/playlist|album|track) via embed JSON state
 * - SoundCloud (soundcloud.com sets, likes, user tracks) via __sc_hydration + v2 API
 * - YouTube / YouTube Music (youtube.com / music.youtube.com playlists) via ytInitialData
 * - Deezer (deezer.com playlists, albums, tracks) via public Deezer JSON API
 * - Yandex Music public playlists (music.yandex.ru / music.yandex.com)
 *
 * Always preserves exact 1 -> 2 -> 3 track order as displayed in the source service.
 */
class ExternalServiceImportClient(
    httpClient: OkHttpClient,
    private val yandexClient: YandexMusicClient
) {
    private val importHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile
    private var cachedSoundCloudClientId: String? = null

    suspend fun importFromUrl(
        rawUrl: String,
        yandexToken: String? = null
    ): Result<ImportedPlaylistResult> = withContext(Dispatchers.IO) {
        runCatching {
            val initialUrl = normalizeUrl(rawUrl)
            val preLower = initialUrl.lowercase()
            val url = if (preLower.contains("spotify.link") ||
                preLower.contains("on.soundcloud.com") ||
                preLower.contains("deezer.page.link") ||
                preLower.contains("clck.ru") ||
                preLower.contains("ya.cc")
            ) {
                resolveRedirect(initialUrl)
            } else {
                initialUrl
            }
            val lower = url.lowercase()

            when {
                lower.contains("spotify.com") || lower.contains("spotify.link") -> {
                    importSpotify(url)
                }

                lower.contains("soundcloud.com") || lower.contains("on.soundcloud.com") -> {
                    importSoundCloud(url)
                }

                lower.contains("youtube.com") || lower.contains("youtu.be") -> {
                    importYouTubePlaylist(url)
                }

                lower.contains("deezer.com") || lower.contains("deezer.page.link") -> {
                    importDeezer(url)
                }

                lower.contains("music.yandex.") -> {
                    importYandexPublicPlaylist(url, yandexToken)
                }

                else -> throw IllegalArgumentException(
                    "Поддерживаются ссылки Spotify, SoundCloud, YouTube Music, Deezer и Яндекс Музыки"
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Spotify (Embed page JSON state — exact playlist/album order, zero API key)
    // -------------------------------------------------------------------------
    private fun importSpotify(url: String): ImportedPlaylistResult {
        val match = Regex("""open\.spotify\.com/(?:intl-[a-z]{2}/)?(playlist|album|track)/([A-Za-z0-9]+)""")
            .find(url)
            ?: throw IllegalArgumentException("Откройте плейлист, альбом или трек Spotify и нажмите импорт")

        val type = match.groupValues[1]
        val id = match.groupValues[2]
        val embedUrl = "https://open.spotify.com/embed/$type/$id"

        val html = fetchText(
            embedUrl,
            headers = mapOf(
                "User-Agent" to MultiSourceAudioClient.WEB_USER_AGENT,
                "Accept-Language" to "ru-RU,ru;q=0.9,en-US;q=0.8"
            )
        ) ?: throw IllegalStateException("Не удалось загрузить страницу Spotify")

        val nextDataJson = extractNextDataJson(html)
        var entity = nextDataJson
            ?.optJSONObject("props")
            ?.optJSONObject("pageProps")
            ?.optJSONObject("state")
            ?.optJSONObject("data")
            ?.optJSONObject("entity")

        if (entity == null) {
            val mainHtml = fetchText(
                "https://open.spotify.com/$type/$id",
                headers = mapOf(
                    "User-Agent" to MultiSourceAudioClient.WEB_USER_AGENT,
                    "Accept-Language" to "ru-RU,ru;q=0.9,en-US;q=0.8"
                )
            )
            if (!mainHtml.isNullOrBlank()) {
                entity = extractSpotifyInitialStateEntity(mainHtml)
            }
        }
        if (entity == null) {
            throw IllegalStateException("Spotify не вернул список треков (возможно, плейлист приватный)")
        }

        val title = entity.optString("name").ifBlank { entity.optString("title") }
            .ifBlank { "Плейлист Spotify" }
        val subtitle = entity.optString("subtitle").ifBlank { "Импортировано из Spotify" }
        val coverUrl = extractSpotifyCover(entity)

        val tracks = mutableListOf<Track>()
        val trackList = entity.optJSONArray("trackList")
            ?: entity.optJSONObject("content")?.optJSONArray("items")

        if (trackList != null && trackList.length() > 0) {
            for (i in 0 until trackList.length()) {
                val item = trackList.optJSONObject(i) ?: continue
                val tTitle = item.optString("title").ifBlank { item.optString("name") }
                    .takeIf { it.isNotBlank() } ?: continue
                val tArtist = item.optString("subtitle").ifBlank { subtitle.ifBlank { "Исполнитель" } }
                val durMs = item.optLong("duration", 0L)
                val uri = item.optString("uri").ifBlank { "${id}_$i" }
                val cleanTrackId = uri.substringAfterLast(":")
                tracks.add(
                    Track(
                        id = "sp_$cleanTrackId",
                        title = tTitle,
                        artist = tArtist,
                        album = if (type == "album") title else "",
                        durationMs = durMs,
                        coverUrl = coverUrl,
                        source = "SPOTIFY"
                    )
                )
            }
        } else if (type == "track") {
            val tTitle = entity.optString("name").ifBlank { title }
            val artistsArr = entity.optJSONArray("artists")
            val tArtist = buildString {
                if (artistsArr != null) {
                    for (i in 0 until artistsArr.length()) {
                        val name = artistsArr.optJSONObject(i)?.optString("name").orEmpty()
                        if (name.isNotBlank()) {
                            if (isNotEmpty()) append(", ")
                            append(name)
                        }
                    }
                }
            }.ifBlank { subtitle }
            tracks.add(
                Track(
                    id = "sp_$id",
                    title = tTitle,
                    artist = tArtist,
                    durationMs = entity.optLong("duration", 0L),
                    coverUrl = coverUrl,
                    source = "SPOTIFY"
                )
            )
        }

        if (tracks.isEmpty()) {
            throw IllegalStateException("В этом плейлисте Spotify не найдено треков")
        }

        val playlist = Playlist(
            id = "imported_sp_${UUID.randomUUID().toString().take(8)}",
            title = title,
            description = "Импортировано из Spotify · ${tracks.size} треков",
            coverUrl = coverUrl,
            trackCount = tracks.size,
            isLikedCollection = false,
            isYandex = false,
            updatedAt = System.currentTimeMillis(),
            customAccentHex = 0xFF1DB954,
            customGradientHex = 0xFF0A2E1A,
            sourceService = "SPOTIFY"
        )
        return ImportedPlaylistResult(playlist, tracks, "Spotify")
    }

    private fun extractSpotifyCover(entity: JSONObject): String? {
        val sources = entity.optJSONObject("visualIdentity")?.optJSONArray("image")
            ?: entity.optJSONObject("coverArt")?.optJSONArray("sources")
        if (sources != null && sources.length() > 0) {
            var bestUrl: String? = null
            var bestWidth = -1
            for (i in 0 until sources.length()) {
                val img = sources.optJSONObject(i) ?: continue
                val url = img.optString("url").takeIf { it.startsWith("http") } ?: continue
                val w = img.optInt("maxWidth", img.optInt("width", 0))
                if (w >= bestWidth) {
                    bestWidth = w
                    bestUrl = url
                }
            }
            if (bestUrl != null) return bestUrl
        }
        return null
    }

    // -------------------------------------------------------------------------
    // SoundCloud (HTML __sc_hydration + v2 resolve/tracks in exact order)
    // -------------------------------------------------------------------------
    private fun importSoundCloud(url: String): ImportedPlaylistResult {
        val cleanUrl = url.substringBefore("?").trimEnd('/')
        val clientId = getSoundCloudClientId()

        // Prefer SoundCloud v2 /resolve API if client_id is available (supports sets, tracks, users, likes)
        if (!clientId.isNullOrBlank()) {
            val encoded = java.net.URLEncoder.encode(cleanUrl, "UTF-8")
            val resolveJson = fetchText(
                "https://api-v2.soundcloud.com/resolve?url=$encoded&client_id=$clientId",
                headers = mapOf("User-Agent" to MultiSourceAudioClient.WEB_USER_AGENT)
            )
            if (!resolveJson.isNullOrBlank()) {
                val root = runCatching { JSONObject(resolveJson) }.getOrNull()
                if (root != null) {
                    val kind = root.optString("kind")
                    when (kind) {
                        "playlist" -> return parseSoundCloudPlaylistJson(root, clientId)
                        "track" -> {
                            val track = parseSoundCloudTrackJson(root)
                                ?: throw IllegalStateException("Не удалось прочитать трек SoundCloud")
                            val playlist = Playlist(
                                id = "imported_sc_${UUID.randomUUID().toString().take(8)}",
                                title = track.title,
                                description = "Трек из SoundCloud · ${track.artist}",
                                coverUrl = track.coverUrl,
                                trackCount = 1,
                                sourceService = "SOUNDCLOUD",
                                customAccentHex = 0xFFFF5500,
                                customGradientHex = 0xFF2B1105
                            )
                            return ImportedPlaylistResult(playlist, listOf(track), "SoundCloud")
                        }
                        "user" -> {
                            val userId = root.optLong("id", -1L)
                            val userName = root.optString("username").ifBlank { "SoundCloud" }
                            if (userId > 0L) {
                                val isLikes = cleanUrl.endsWith("/likes")
                                val endpoint = if (isLikes) {
                                    "https://api-v2.soundcloud.com/users/$userId/likes?client_id=$clientId&limit=100"
                                } else {
                                    "https://api-v2.soundcloud.com/users/$userId/tracks?client_id=$clientId&limit=100"
                                }
                                val listJson = fetchText(endpoint)?.let { runCatching { JSONObject(it) }.getOrNull() }
                                val collection = listJson?.optJSONArray("collection") ?: JSONArray()
                                val tracks = buildList {
                                    for (i in 0 until collection.length()) {
                                        val entry = collection.optJSONObject(i) ?: continue
                                        val trackObj = entry.optJSONObject("track") ?: entry
                                        if (trackObj.optString("kind", "track") == "track") {
                                            parseSoundCloudTrackJson(trackObj)?.let { add(it) }
                                        }
                                    }
                                }
                                if (tracks.isNotEmpty()) {
                                    val title = if (isLikes) "Лайки $userName (SoundCloud)" else "$userName · SoundCloud"
                                    val playlist = Playlist(
                                        id = "imported_sc_${UUID.randomUUID().toString().take(8)}",
                                        title = title,
                                        description = "Импортировано из SoundCloud · ${tracks.size} треков",
                                        coverUrl = tracks.firstOrNull()?.coverUrl,
                                        trackCount = tracks.size,
                                        sourceService = "SOUNDCLOUD",
                                        customAccentHex = 0xFFFF5500,
                                        customGradientHex = 0xFF2B1105
                                    )
                                    return ImportedPlaylistResult(playlist, tracks, "SoundCloud")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Fallback: scrape window.__sc_hydration from the SoundCloud page HTML
        val html = fetchText(cleanUrl)
            ?: throw IllegalStateException("Не удалось открыть страницу SoundCloud")
        val hydration = extractScHydration(html)
            ?: throw IllegalStateException("Откройте конкретный плейлист, лайки или трек в SoundCloud")

        for (i in 0 until hydration.length()) {
            val node = hydration.optJSONObject(i) ?: continue
            val hydratable = node.optString("hydratable")
            val data = node.optJSONObject("data") ?: continue
            if (hydratable == "playlist") {
                return parseSoundCloudPlaylistJson(data, clientId)
            } else if (hydratable == "sound") {
                val track = parseSoundCloudTrackJson(data) ?: continue
                val playlist = Playlist(
                    id = "imported_sc_${UUID.randomUUID().toString().take(8)}",
                    title = track.title,
                    description = "SoundCloud · ${track.artist}",
                    coverUrl = track.coverUrl,
                    trackCount = 1,
                    sourceService = "SOUNDCLOUD",
                    customAccentHex = 0xFFFF5500,
                    customGradientHex = 0xFF2B1105
                )
                return ImportedPlaylistResult(playlist, listOf(track), "SoundCloud")
            }
        }

        throw IllegalStateException("На этой странице SoundCloud не найден плейлист или трек")
    }

    private fun parseSoundCloudPlaylistJson(root: JSONObject, clientId: String?): ImportedPlaylistResult {
        val title = root.optString("title").ifBlank { "Плейлист SoundCloud" }
        val artwork = root.optString("artwork_url")
            .takeIf { it.startsWith("http") }
            ?.replace("-large.", "-t500x500.")
        val rawTracks = root.optJSONArray("tracks") ?: JSONArray()

        // Preserve exact ID order because SoundCloud often returns full objects for the first ~5 tracks
        // and stub {id: ...} objects for the remaining tracks in the playlist!
        val orderedIds = mutableListOf<Long>()
        val resolvedById = HashMap<Long, Track>()
        val missingIds = mutableListOf<Long>()

        for (i in 0 until rawTracks.length()) {
            val obj = rawTracks.optJSONObject(i) ?: continue
            val id = obj.optLong("id", -1L)
            if (id <= 0L) continue
            orderedIds.add(id)
            val parsed = parseSoundCloudTrackJson(obj)
            if (parsed != null) {
                resolvedById[id] = parsed
            } else {
                missingIds.add(id)
            }
        }

        if (missingIds.isNotEmpty() && !clientId.isNullOrBlank()) {
            missingIds.chunked(40).forEach { chunk ->
                val idsParam = chunk.joinToString(",")
                val json = fetchText(
                    "https://api-v2.soundcloud.com/tracks?ids=$idsParam&client_id=$clientId",
                    headers = mapOf("User-Agent" to MultiSourceAudioClient.WEB_USER_AGENT)
                )
                val arr = json?.let { runCatching { JSONArray(it) }.getOrNull() }
                if (arr != null) {
                    for (j in 0 until arr.length()) {
                        val obj = arr.optJSONObject(j) ?: continue
                        val id = obj.optLong("id", -1L)
                        parseSoundCloudTrackJson(obj)?.let { resolvedById[id] = it }
                    }
                }
            }
        }

        val orderedTracks = orderedIds.mapNotNull { resolvedById[it] }
        if (orderedTracks.isEmpty()) {
            throw IllegalStateException("Плейлист SoundCloud пуст или закрыт")
        }

        val playlist = Playlist(
            id = "imported_sc_${UUID.randomUUID().toString().take(8)}",
            title = title,
            description = "Импортировано из SoundCloud · ${orderedTracks.size} треков",
            coverUrl = artwork ?: orderedTracks.firstOrNull()?.coverUrl,
            trackCount = orderedTracks.size,
            sourceService = "SOUNDCLOUD",
            customAccentHex = 0xFFFF5500,
            customGradientHex = 0xFF2B1105
        )
        return ImportedPlaylistResult(playlist, orderedTracks, "SoundCloud")
    }

    private fun parseSoundCloudTrackJson(obj: JSONObject): Track? {
        val id = obj.optLong("id", -1L)
        val title = obj.optString("title").takeIf { it.isNotBlank() } ?: return null
        val user = obj.optJSONObject("user")?.optString("username").orEmpty().ifBlank { "SoundCloud" }
        val durationMs = obj.optLong("duration", 0L)
        val cover = obj.optString("artwork_url")
            .takeIf { it.startsWith("http") }
            ?.replace("-large.", "-t500x500.")
            ?: obj.optJSONObject("user")?.optString("avatar_url")
                ?.takeIf { it.startsWith("http") }
                ?.replace("-large.", "-t500x500.")

        // Split "Artist - Title" pattern common on SoundCloud
        val (cleanArtist, cleanTitle) = if (title.contains(" - ")) {
            val parts = title.split(" - ", limit = 2)
            parts[0].trim().ifBlank { user } to parts[1].trim().ifBlank { title }
        } else {
            user to title
        }

        return Track(
            id = "sc_$id",
            title = cleanTitle,
            artist = cleanArtist,
            durationMs = durationMs,
            coverUrl = cover,
            source = "SOUNDCLOUD"
        )
    }

    private fun getSoundCloudClientId(): String? {
        cachedSoundCloudClientId?.let { return it }
        return runCatching {
            val homeHtml = fetchText("https://soundcloud.com") ?: return@runCatching null
            val scriptUrls = Regex("""https://a-v2\.sndcdn\.com/assets/[A-Za-z0-9\-_.]+\.js""")
                .findAll(homeHtml)
                .map { it.value }
                .toList()
                .reversed()
                .take(5)
            for (jsUrl in scriptUrls) {
                val js = fetchText(jsUrl) ?: continue
                val found = Regex("""client_id\s*[:=]\s*["']([A-Za-z0-9]{24,40})["']""")
                    .find(js)?.groupValues?.getOrNull(1)
                if (!found.isNullOrBlank()) {
                    cachedSoundCloudClientId = found
                    return@runCatching found
                }
            }
            null
        }.getOrNull()
    }

    // -------------------------------------------------------------------------
    // YouTube / YouTube Music Playlist (ytInitialData — exact order)
    // -------------------------------------------------------------------------
    private fun importYouTubePlaylist(url: String): ImportedPlaylistResult {
        val listId = Regex("""[?&]list=([A-Za-z0-9_\-]+)""").find(url)?.groupValues?.getOrNull(1)
            ?: throw IllegalArgumentException("Вставьте ссылку на плейлист YouTube или YouTube Music (?list=...)")

        val playlistUrl = "https://www.youtube.com/playlist?list=$listId&hl=en"
        val html = fetchText(
            playlistUrl,
            headers = mapOf(
                "User-Agent" to MultiSourceAudioClient.WEB_USER_AGENT,
                "Accept-Language" to "en-US,en;q=0.9",
                "Cookie" to "CONSENT=YES+cb.20210328-17-p0.en+FX+667"
            )
        ) ?: throw IllegalStateException("Не удалось загрузить плейлист YouTube")

        val initialJson = extractJsonAssignment(html, "var ytInitialData = ")
            ?: extractJsonAssignment(html, "window[\"ytInitialData\"] = ")
            ?: throw IllegalStateException("Не удалось разобрать данные плейлиста YouTube")

        val title = initialJson.optJSONObject("metadata")
            ?.optJSONObject("playlistMetadataRenderer")
            ?.optString("title")
            ?.takeIf { it.isNotBlank() }
            ?: "Плейлист YouTube Music"

        val tracks = mutableListOf<Track>()
        collectYouTubePlaylistVideos(initialJson, tracks)

        if (tracks.isEmpty()) {
            throw IllegalStateException("Треки в плейлисте YouTube не найдены (возможно, он приватный)")
        }

        val playlist = Playlist(
            id = "imported_yt_${UUID.randomUUID().toString().take(8)}",
            title = title,
            description = "Импортировано из YouTube Music · ${tracks.size} треков",
            coverUrl = tracks.firstOrNull()?.coverUrl,
            trackCount = tracks.size,
            sourceService = "YOUTUBE",
            customAccentHex = 0xFFFF3B30,
            customGradientHex = 0xFF2C0B0B
        )
        return ImportedPlaylistResult(playlist, tracks, "YouTube Music")
    }

    private fun collectYouTubePlaylistVideos(node: Any?, out: MutableList<Track>) {
        when (node) {
            is JSONObject -> {
                val renderer = node.optJSONObject("playlistVideoRenderer")
                if (renderer != null) {
                    val videoId = renderer.optString("videoId").takeIf { it.isNotBlank() }
                    val rawTitle = extractRunsText(renderer.optJSONObject("title"))
                    val rawChannel = extractRunsText(renderer.optJSONObject("shortBylineText"))
                        .removeSuffix(" - Topic")
                        .trim()
                    val lengthSec = renderer.optString("lengthSeconds").toLongOrNull() ?: 0L
                    if (videoId != null && rawTitle.isNotBlank()) {
                        val (artist, cleanTitle) = if (rawTitle.contains(" - ")) {
                            val parts = rawTitle.split(" - ", limit = 2)
                            parts[0].trim().ifBlank { rawChannel } to parts[1].trim().ifBlank { rawTitle }
                        } else {
                            rawChannel.ifBlank { "YouTube Music" } to rawTitle
                        }
                        out.add(
                            Track(
                                id = "yt_$videoId",
                                youtubeVideoId = videoId,
                                title = InnerTubeClient.cleanTrackTitle(cleanTitle),
                                artist = InnerTubeClient.cleanArtistName(artist),
                                durationMs = lengthSec * 1000L,
                                coverUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                                source = "YOUTUBE"
                            )
                        )
                    }
                    return
                }
                val musicItem = node.optJSONObject("musicResponsiveListItemRenderer")
                if (musicItem != null) {
                    val videoId = musicItem.optJSONObject("playlistItemData")?.optString("videoId")
                        ?.takeIf { it.isNotBlank() }
                        ?: musicItem.optJSONObject("overlay")
                            ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                            ?.optJSONObject("content")
                            ?.optJSONObject("musicPlayButtonRenderer")
                            ?.optJSONObject("playNavigationEndpoint")
                            ?.optJSONObject("watchEndpoint")
                            ?.optString("videoId")
                            ?.takeIf { it.isNotBlank() }
                    val flexCols = musicItem.optJSONArray("flexColumns")
                    val colTitle = flexCols?.optJSONObject(0)
                        ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                        ?.optJSONObject("text")
                        ?.let(::extractRunsText)
                        .orEmpty()
                    val colArtist = flexCols?.optJSONObject(1)
                        ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                        ?.optJSONObject("text")
                        ?.let(::extractRunsText)
                        ?.substringBefore(" • ")
                        ?.trim()
                        .orEmpty()
                    if (videoId != null && colTitle.isNotBlank()) {
                        out.add(
                            Track(
                                id = "yt_$videoId",
                                youtubeVideoId = videoId,
                                title = InnerTubeClient.cleanTrackTitle(colTitle),
                                artist = InnerTubeClient.cleanArtistName(colArtist.ifBlank { "YouTube Music" }),
                                coverUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                                source = "YOUTUBE"
                            )
                        )
                    }
                    return
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    collectYouTubePlaylistVideos(node.opt(key), out)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectYouTubePlaylistVideos(node.opt(i), out)
                }
            }
        }
    }

    private fun extractRunsText(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText")
        if (simple.isNotBlank()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        return buildString {
            for (i in 0 until runs.length()) {
                append(runs.optJSONObject(i)?.optString("text").orEmpty())
            }
        }.trim()
    }

    // -------------------------------------------------------------------------
    // Deezer (public zero-auth REST API — exact order)
    // -------------------------------------------------------------------------
    private fun importDeezer(url: String): ImportedPlaylistResult {
        val match = Regex("""deezer\.com/(?:[a-z]{2}/)?(playlist|album|track)/(\d+)""").find(url)
            ?: throw IllegalArgumentException("Вставьте ссылку на плейлист, альбом или трек Deezer")
        val type = match.groupValues[1]
        val id = match.groupValues[2]

        val raw = fetchText("https://api.deezer.com/$type/$id")
            ?: throw IllegalStateException("Deezer не отвечает")
        val root = JSONObject(raw)
        if (root.has("error")) {
            throw IllegalStateException("Плейлист Deezer недоступен")
        }

        val title = root.optString("title").ifBlank { "Deezer" }
        val cover = root.optString("picture_xl").ifBlank {
            root.optString("cover_xl").ifBlank { root.optString("picture_medium") }
        }.takeIf { it.startsWith("http") }

        val tracks = mutableListOf<Track>()
        if (type == "track") {
            parseDeezerTrack(root, cover)?.let { tracks.add(it) }
        } else {
            val firstTracksObj = root.optJSONObject("tracks")
            val dataArr = firstTracksObj?.optJSONArray("data") ?: JSONArray()
            for (i in 0 until dataArr.length()) {
                val item = dataArr.optJSONObject(i) ?: continue
                parseDeezerTrack(item, cover)?.let { tracks.add(it) }
            }
            var nextUrl: String? = firstTracksObj?.optString("next")
                ?.takeIf { it.startsWith("http") }
                ?: if (tracks.size >= 25) "https://api.deezer.com/$type/$id/tracks?index=${tracks.size}&limit=100" else null
            var pages = 0
            while (!nextUrl.isNullOrBlank() && pages < 4) {
                pages++
                val pageRaw = fetchText(nextUrl) ?: break
                val pageJson = runCatching { JSONObject(pageRaw) }.getOrNull() ?: break
                val pageArr = pageJson.optJSONArray("data") ?: break
                if (pageArr.length() == 0) break
                for (i in 0 until pageArr.length()) {
                    val item = pageArr.optJSONObject(i) ?: continue
                    parseDeezerTrack(item, cover)?.let { tracks.add(it) }
                }
                nextUrl = pageJson.optString("next").takeIf { it.startsWith("http") }
            }
        }

        if (tracks.isEmpty()) {
            throw IllegalStateException("В плейлисте Deezer не найдено треков")
        }

        val playlist = Playlist(
            id = "imported_dz_${UUID.randomUUID().toString().take(8)}",
            title = title,
            description = "Импортировано из Deezer · ${tracks.size} треков",
            coverUrl = cover ?: tracks.firstOrNull()?.coverUrl,
            trackCount = tracks.size,
            sourceService = "DEEZER",
            customAccentHex = 0xFFA238FF,
            customGradientHex = 0xFF1D0D33
        )
        return ImportedPlaylistResult(playlist, tracks, "Deezer")
    }

    private fun parseDeezerTrack(obj: JSONObject, fallbackCover: String?): Track? {
        val id = obj.optLong("id", -1L)
        val title = obj.optString("title").takeIf { it.isNotBlank() } ?: return null
        val artist = obj.optJSONObject("artist")?.optString("name").orEmpty().ifBlank { "Исполнитель" }
        val albumObj = obj.optJSONObject("album")
        val album = albumObj?.optString("title").orEmpty()
        val cover = albumObj?.optString("cover_xl")?.takeIf { it.startsWith("http") }
            ?: albumObj?.optString("cover_medium")?.takeIf { it.startsWith("http") }
            ?: fallbackCover
        val durSec = obj.optLong("duration", 0L)
        return Track(
            id = "dz_$id",
            title = title,
            artist = artist,
            album = album,
            durationMs = durSec * 1000L,
            coverUrl = cover,
            source = "DEEZER"
        )
    }

    // -------------------------------------------------------------------------
    // Public Yandex Music Playlist URL
    // -------------------------------------------------------------------------
    private suspend fun importYandexPublicPlaylist(
        url: String,
        token: String?
    ): ImportedPlaylistResult {
        val legacyMatch = Regex("""music\.yandex\.[a-z]+/users/([^/?#]+)/playlists/(\d+)""").find(url)
        if (legacyMatch != null) {
            val owner = legacyMatch.groupValues[1]
            val kind = legacyMatch.groupValues[2].toLongOrNull()
                ?: throw IllegalArgumentException("Неверный номер плейлиста Яндекса")
            val (playlist, tracks) = yandexClient.fetchPublicPlaylistByUserAndKind(owner, kind, token)
                .getOrThrow()
            if (tracks.isEmpty()) throw IllegalStateException("Плейлист Яндекс Музыки пуст или скрыт")
            return ImportedPlaylistResult(playlist, tracks, "Яндекс Музыка")
        }

        val uuidMatch = Regex("""music\.yandex\.[a-z]+/playlists/([A-Za-z0-9.\-_]+)""").find(url)
            ?: throw IllegalArgumentException("Вставьте ссылку вида music.yandex.ru/users/.../playlists/... или music.yandex.ru/playlists/...")
        val uuid = uuidMatch.groupValues[1]

        // Try Yandex public playlist UUID API first
        val apiRaw = fetchText(
            "https://api.music.yandex.net/playlist/$uuid",
            headers = buildMap {
                put("Accept-Language", "ru")
                put("X-Yandex-Music-Client", "YandexMusicAndroid/24023621")
                if (!token.isNullOrBlank()) put("Authorization", "OAuth $token")
            }
        )
        if (!apiRaw.isNullOrBlank()) {
            val resultObj = runCatching { JSONObject(apiRaw).optJSONObject("result") }.getOrNull()
            val ownerUid = resultObj?.optJSONObject("owner")?.optString("uid")
            val kind = resultObj?.optLong("kind", -1L)?.takeIf { it > 0L }
            if (!ownerUid.isNullOrBlank() && kind != null) {
                val (playlist, tracks) = yandexClient.fetchPublicPlaylistByUserAndKind(ownerUid, kind, token)
                    .getOrThrow()
                if (tracks.isNotEmpty()) {
                    return ImportedPlaylistResult(playlist, tracks, "Яндекс Музыка")
                }
            }
        }

        // Fallback: scrape owner & kind from public web page HTML
        val html = fetchText(url)
            ?: throw IllegalStateException("Не удалось открыть страницу плейлиста Яндекс Музыки")
        val ownerInHtml = Regex(""""owner"\s*:\s*\{[^}]*"login"\s*:\s*"([^"]+)"""").find(html)?.groupValues?.getOrNull(1)
            ?: Regex(""""uid"\s*:\s*(\d+)""").find(html)?.groupValues?.getOrNull(1)
        val kindInHtml = Regex(""""kind"\s*:\s*(\d+)""").find(html)?.groupValues?.getOrNull(1)?.toLongOrNull()
        if (!ownerInHtml.isNullOrBlank() && kindInHtml != null) {
            val (playlist, tracks) = yandexClient.fetchPublicPlaylistByUserAndKind(ownerInHtml, kindInHtml, token)
                .getOrThrow()
            if (tracks.isNotEmpty()) {
                return ImportedPlaylistResult(playlist, tracks, "Яндекс Музыка")
            }
        }
        throw IllegalStateException("Плейлист Яндекс Музыки пуст или недоступен по этой ссылке")
    }

    // -------------------------------------------------------------------------
    // HTTP & Parsing Helpers
    // -------------------------------------------------------------------------
    private fun normalizeUrl(raw: String): String {
        val extracted = Regex("""https?://\S+""").find(raw.trim())?.value ?: raw.trim()
        return if (extracted.startsWith("http://") || extracted.startsWith("https://")) {
            extracted
        } else {
            "https://$extracted"
        }
    }

    private fun resolveRedirect(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", MultiSourceAudioClient.WEB_USER_AGENT)
            .get()
            .build()
        return runCatching {
            importHttpClient.newCall(req).execute().use { it.request.url.toString() }
        }.getOrDefault(url)
    }

    private fun fetchText(url: String, headers: Map<String, String> = emptyMap()): String? {
        val builder = Request.Builder().url(url).get()
        if (!headers.containsKey("User-Agent")) {
            builder.header("User-Agent", MultiSourceAudioClient.WEB_USER_AGENT)
        }
        headers.forEach { (k, v) -> builder.header(k, v) }
        return runCatching {
            importHttpClient.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                resp.body?.string()
            }
        }.getOrNull()
    }

    private fun extractSpotifyInitialStateEntity(html: String): JSONObject? {
        val match = Regex("""<script[^>]*id=["']initial-state["'][^>]*>([\s\S]*?)</script>""").find(html)
            ?: return null
        val payload = match.groupValues[1].trim()
        if (payload.isBlank()) return null
        val decoded = if (payload.startsWith("{")) {
            payload
        } else {
            runCatching { String(java.util.Base64.getDecoder().decode(payload), Charsets.UTF_8) }.getOrNull() ?: return null
        }
        val root = runCatching { JSONObject(decoded) }.getOrNull() ?: return null
        val entities = root.optJSONObject("entities")?.optJSONObject("items") ?: return null
        val keys = entities.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val candidate = entities.optJSONObject(k) ?: continue
            if (candidate.has("content") || candidate.has("trackList") || candidate.has("name")) {
                return candidate
            }
        }
        return null
    }

    private fun extractNextDataJson(html: String): JSONObject? {
        val marker = "id=\"__NEXT_DATA__\""
        val idx = html.indexOf(marker)
        if (idx < 0) return null
        val start = html.indexOf('>', idx)
        if (start < 0) return null
        val end = html.indexOf("</script>", start)
        if (end < 0) return null
        val jsonStr = html.substring(start + 1, end).trim()
        return runCatching { JSONObject(jsonStr) }.getOrNull()
    }

    private fun extractScHydration(html: String): JSONArray? {
        val marker = "window.__sc_hydration = "
        val idx = html.indexOf(marker)
        if (idx < 0) return null
        val start = idx + marker.length
        val end = html.indexOf(";</script>", start)
        if (end < 0) return null
        return runCatching { JSONArray(html.substring(start, end).trim()) }.getOrNull()
    }

    private fun extractJsonAssignment(html: String, marker: String): JSONObject? {
        val idx = html.indexOf(marker)
        if (idx < 0) return null
        val start = idx + marker.length
        val end = html.indexOf(";</script>", start).takeIf { it > start } ?: return null
        return runCatching { JSONObject(html.substring(start, end).trim()) }.getOrNull()
    }
}
