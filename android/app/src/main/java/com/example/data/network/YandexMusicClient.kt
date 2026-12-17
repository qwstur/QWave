package com.example.data.network

import com.example.data.model.AudioQuality
import com.example.data.model.Playlist
import com.example.data.model.Track
import com.example.data.model.WaveTuning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class YandexAccountInfo(
    val uid: String,
    val login: String?,
    val displayName: String?,
    val hasPlus: Boolean
)

class YandexGeoBlockedException(
    val httpCode: Int = 451,
    message: String = "Контент Яндекс Музыки недоступен в вашем регионе ($httpCode)"
) : IllegalStateException(message)

data class YandexEditorialPlaylist(
    val id: String,
    val ownerUid: String,
    val kind: Long,
    val title: String,
    val subtitle: String = "",
    val description: String = "",
    val coverUrl: String? = null,
    val kindTag: String = "editorial",
    val trackCount: Int = 0,
    val tracks: List<Track> = emptyList()
)

data class YandexHomeLandingData(
    val personalPlaylists: List<YandexEditorialPlaylist> = emptyList(),
    val editorialPlaylists: List<YandexEditorialPlaylist> = emptyList(),
    val chartTracks: List<Track> = emptyList(),
    val isGeoBlocked: Boolean = false
)

class YandexMusicClient(private val httpClient: OkHttpClient) {

    private val fastSearchHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(1500, TimeUnit.MILLISECONDS)
        .readTimeout(2000, TimeUnit.MILLISECONDS)
        .callTimeout(2300, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val landingHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(3500, TimeUnit.MILLISECONDS)
        .callTimeout(4200, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    suspend fun fetchAccountStatus(token: String): Result<YandexAccountInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url("$BASE_URL/account/status")
                .header("Authorization", "OAuth $token")
                .header("Accept-Language", "ru")
                .header("X-Yandex-Music-Client", CLIENT_HEADER)
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IllegalStateException("Яндекс вернул ошибку ${response.code}")
                }
                val root = JSONObject(body)
                val result = root.optJSONObject("result")
                    ?: throw IllegalStateException("Пустой ответ аккаунта Яндекса")
                val account = result.optJSONObject("account")
                    ?: throw IllegalStateException("Токен недействителен или устарел")
                val uid = account.optString("uid").takeIf { it.isNotBlank() }
                    ?: account.optLong("uid", -1L).takeIf { it > 0 }?.toString()
                    ?: throw IllegalStateException("Не удалось определить ID аккаунта")

                val login = account.optString("login").takeIf { it.isNotBlank() }
                val displayName = account.optString("displayName").takeIf { it.isNotBlank() }
                    ?: account.optString("fullName").takeIf { it.isNotBlank() }
                    ?: login
                val plus = result.optJSONObject("plus")?.optBoolean("hasPlus", false) ?: false

                YandexAccountInfo(
                    uid = uid,
                    login = login,
                    displayName = displayName,
                    hasPlus = plus
                )
            }
        }
    }

    suspend fun fetchLikedTrackIds(token: String, uid: String): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url("$BASE_URL/users/$uid/likes/tracks")
                .header("Authorization", "OAuth $token")
                .header("X-Yandex-Music-Client", CLIENT_HEADER)
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Не удалось загрузить «Мне нравится» (${response.code})")
                }
                val root = JSONObject(response.body?.string().orEmpty())
                val library = root.optJSONObject("result")?.optJSONObject("library")
                val tracks = library?.optJSONArray("tracks") ?: JSONArray()
                buildList {
                    for (i in 0 until tracks.length()) {
                        val item = tracks.optJSONObject(i) ?: continue
                        val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                        val albumId = item.optString("albumId").takeIf { it.isNotBlank() }
                        add(if (albumId != null) "$id:$albumId" else id)
                    }
                }
            }
        }
    }

    suspend fun fetchTracksByIds(
        token: String,
        trackIds: List<String>,
        markLiked: Boolean = false
    ): Result<List<Track>> = fetchTracksByIdsInternal(
        token = token.takeIf { it.isNotBlank() },
        trackIds = trackIds,
        likedIds = emptySet(),
        markAllLiked = markLiked
    )

    private suspend fun fetchTracksByIdsInternal(
        token: String?,
        trackIds: List<String>,
        likedIds: Set<String> = emptySet(),
        markAllLiked: Boolean = false
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        runCatching {
            if (trackIds.isEmpty()) return@runCatching emptyList()
            val byRawId = HashMap<String, Track>(trackIds.size)
            trackIds.chunked(80).forEach { chunk ->
                val form = FormBody.Builder()
                    .add("track-ids", chunk.joinToString(","))
                    .add("with-positions", "false")
                    .build()
                val reqBuilder = Request.Builder()
                    .url("$BASE_URL/tracks")
                    .header("Accept-Language", "ru")
                    .header("X-Yandex-Music-Client", CLIENT_HEADER)
                    .post(form)
                if (!token.isNullOrBlank()) {
                    reqBuilder.header("Authorization", "OAuth $token")
                }

                httpClient.newCall(reqBuilder.build()).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (isGeoBlockResponse(response.code, body)) {
                        throw YandexGeoBlockedException(response.code)
                    }
                    if (response.isSuccessful && body.isNotBlank()) {
                        val root = JSONObject(body)
                        val arr = root.optJSONArray("result") ?: JSONArray()
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val rawIdForLike = obj.optNonBlankString("id")
                            val liked = markAllLiked || (rawIdForLike != null && rawIdForLike in likedIds)
                            val parsed = parseTrackJson(obj, isLiked = liked) ?: continue
                            val rawId = parsed.yandexId ?: continue
                            byRawId[rawId] = parsed
                        }
                    }
                }
            }
            // Emit tracks strictly in the exact input order returned by Yandex Music
            val seen = HashSet<String>(trackIds.size)
            buildList(trackIds.size) {
                for (entry in trackIds) {
                    val rawId = entry.substringBefore(":")
                    if (seen.add(rawId)) {
                        byRawId[rawId]?.let { add(it) }
                    }
                }
            }
        }
    }

    suspend fun fetchUserPlaylists(token: String, uid: String): Result<List<Playlist>> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url("$BASE_URL/users/$uid/playlists/list")
                .header("Authorization", "OAuth $token")
                .header("Accept-Language", "ru")
                .header("X-Yandex-Music-Client", CLIENT_HEADER)
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (isGeoBlockResponse(response.code, body)) {
                    throw YandexGeoBlockedException(response.code)
                }
                if (!response.isSuccessful) {
                    throw IllegalStateException("Ошибка загрузки плейлистов (${response.code})")
                }
                val root = JSONObject(body)
                val arr = root.optJSONArray("result") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val kind = obj.optLong("kind", -1L)
                        if (kind < 0L) continue
                        val ownerUid = obj.optJSONObject("owner")?.optNonBlankString("uid") ?: uid
                        val title = obj.optNonBlankString("title") ?: "Плейлист #$kind"
                        val desc = obj.optNonBlankString("description").orEmpty()
                        val count = obj.optInt("trackCount", 0)
                        val coverUri = extractPlaylistCoverUri(obj)

                        add(
                            Playlist(
                                id = "yandex_${ownerUid}_$kind",
                                yandexKind = kind,
                                yandexOwnerUid = ownerUid,
                                title = title,
                                description = desc,
                                coverUrl = formatCoverUrl(coverUri),
                                trackCount = count,
                                isLikedCollection = false,
                                isYandex = true,
                                updatedAt = System.currentTimeMillis(),
                                sourceService = "YANDEX"
                            )
                        )
                    }
                }
            }
        }
    }

    suspend fun fetchPlaylistTracks(
        token: String,
        ownerUid: String,
        kind: Long,
        likedIds: Set<String>
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url("$BASE_URL/users/$ownerUid/playlists/$kind?rich-tracks=true")
                .header("Authorization", "OAuth $token")
                .header("Accept-Language", "ru")
                .header("X-Yandex-Music-Client", CLIENT_HEADER)
                .get()
                .build()

            val tracksArr = httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (isGeoBlockResponse(response.code, body)) {
                    throw YandexGeoBlockedException(response.code)
                }
                if (!response.isSuccessful) {
                    throw IllegalStateException("Не удалось открыть плейлист (${response.code})")
                }
                val root = JSONObject(body)
                root.optJSONObject("result")?.optJSONArray("tracks") ?: JSONArray()
            }
            parsePlaylistTracksWithHydration(tracksArr, token = token, likedIds = likedIds)
        }
    }

    /**
     * Fetches a public (or authenticated) Yandex Music playlist by username/uid and kind in exact order.
     */
    suspend fun fetchPublicPlaylistByUserAndKind(
        owner: String,
        kind: Long,
        token: String? = null
    ): Result<Pair<Playlist, List<Track>>> = withContext(Dispatchers.IO) {
        runCatching {
            val reqBuilder = Request.Builder()
                .url("$BASE_URL/users/$owner/playlists/$kind?rich-tracks=true")
                .header("Accept-Language", "ru")
                .header("X-Yandex-Music-Client", CLIENT_HEADER)
                .get()
            if (!token.isNullOrBlank()) {
                reqBuilder.header("Authorization", "OAuth $token")
            }

            val resultObj = landingHttpClient.newCall(reqBuilder.build()).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (isGeoBlockResponse(response.code, body)) {
                    throw YandexGeoBlockedException(response.code)
                }
                if (!response.isSuccessful) {
                    throw IllegalStateException("Плейлист Яндекса недоступен (${response.code})")
                }
                val root = JSONObject(body)
                root.optJSONObject("result")
                    ?: throw IllegalStateException("Плейлист не найден")
            }
            val title = resultObj.optNonBlankString("title") ?: "Плейлист Яндекса"
            val desc = resultObj.optNonBlankString("description").orEmpty()
            val coverUri = extractPlaylistCoverUri(resultObj)
            val tracksArr = resultObj.optJSONArray("tracks") ?: JSONArray()
            val tracks = parsePlaylistTracksWithHydration(tracksArr, token = token, likedIds = emptySet())
            val playlist = Playlist(
                id = "imported_ym_${owner}_${kind}_${System.currentTimeMillis() % 10000}",
                title = title,
                description = desc.ifBlank { "Импортировано из Яндекс Музыки" },
                coverUrl = formatCoverUrl(coverUri) ?: tracks.firstOrNull()?.coverUrl,
                trackCount = tracks.size,
                isLikedCollection = false,
                isYandex = false,
                updatedAt = System.currentTimeMillis(),
                sourceService = "YANDEX"
            )
            playlist to tracks
        }
    }

    /**
     * Fetches a public or editorial Yandex Music playlist by UUID (`GET /playlist/{uuid}`).
     */
    suspend fun fetchPlaylistByUuid(
        uuid: String,
        token: String? = null,
        likedIds: Set<String> = emptySet()
    ): Result<Pair<Playlist, List<Track>>> = withContext(Dispatchers.IO) {
        runCatching {
            val reqBuilder = Request.Builder()
                .url("$BASE_URL/playlist/$uuid?rich-tracks=true")
                .header("Accept-Language", "ru")
                .header("X-Yandex-Music-Client", CLIENT_HEADER)
                .get()
            if (!token.isNullOrBlank()) {
                reqBuilder.header("Authorization", "OAuth $token")
            }

            val resultObj = landingHttpClient.newCall(reqBuilder.build()).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (isGeoBlockResponse(response.code, body)) {
                    throw YandexGeoBlockedException(response.code)
                }
                if (!response.isSuccessful) {
                    throw IllegalStateException("Плейлист Яндекса недоступен (${response.code})")
                }
                JSONObject(body).optJSONObject("result")
                    ?: throw IllegalStateException("Плейлист не найден")
            }
            val ownerUid = resultObj.optJSONObject("owner")?.optNonBlankString("uid")
                ?: resultObj.optJSONObject("owner")?.optNonBlankString("login")
                ?: "yandex"
            val kind = resultObj.optLong("kind", -1L).takeIf { it >= 0L }
            val title = resultObj.optNonBlankString("title") ?: "Плейлист Яндекса"
            val desc = resultObj.optNonBlankString("description").orEmpty()
            val coverUri = extractPlaylistCoverUri(resultObj)
            val tracksArr = resultObj.optJSONArray("tracks") ?: JSONArray()
            var tracks = parsePlaylistTracksWithHydration(tracksArr, token = token, likedIds = likedIds)
            if (tracks.isEmpty() && kind != null) {
                tracks = fetchPublicPlaylistByUserAndKind(ownerUid, kind, token).getOrNull()?.second.orEmpty()
            }
            val playlist = Playlist(
                id = if (kind != null) "yandex_${ownerUid}_$kind" else "ym_uuid_$uuid",
                yandexKind = kind,
                yandexOwnerUid = ownerUid,
                title = title,
                description = desc.ifBlank { "Подборка Яндекс Музыки" },
                coverUrl = formatCoverUrl(coverUri) ?: tracks.firstOrNull()?.coverUrl,
                trackCount = tracks.size,
                isLikedCollection = false,
                isYandex = false,
                updatedAt = System.currentTimeMillis(),
                sourceService = "YANDEX"
            )
            playlist to tracks
        }
    }

    /**
     * Appends Yandex tracks to an existing Yandex Music playlist in exact order using the playlist revision API.
     */
    suspend fun addTracksToPlaylist(
        token: String,
        ownerUid: String,
        kind: Long,
        tracks: List<Track>
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val yandexTracks = tracks.filter { !it.yandexId.isNullOrBlank() }
            if (yandexTracks.isEmpty()) return@runCatching 0

            val metaReq = Request.Builder()
                .url("$BASE_URL/users/$ownerUid/playlists/$kind")
                .header("Authorization", "OAuth $token")
                .header("X-Yandex-Music-Client", CLIENT_HEADER)
                .get()
                .build()

            val (revision, insertAt) = httpClient.newCall(metaReq).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Не удалось получить ревизию плейлиста (${response.code})")
                }
                val result = JSONObject(response.body?.string().orEmpty()).optJSONObject("result")
                    ?: throw IllegalStateException("Плейлист не найден")
                val rev = result.optInt("revision", 1)
                val count = result.optInt("trackCount", 0)
                rev to count
            }

            val tracksJson = JSONArray()
            yandexTracks.forEach { t ->
                val raw = t.yandexId!!.substringBefore(":")
                tracksJson.put(JSONObject().apply {
                    put("id", raw)
                })
            }
            val diffArr = JSONArray().put(
                JSONObject().apply {
                    put("op", "insert")
                    put("at", insertAt)
                    put("tracks", tracksJson)
                }
            )

            val form = FormBody.Builder()
                .add("diff", diffArr.toString())
                .add("revision", revision.toString())
                .build()

            val changeReq = Request.Builder()
                .url("$BASE_URL/users/$ownerUid/playlists/$kind/change")
                .header("Authorization", "OAuth $token")
                .header("X-Yandex-Music-Client", CLIENT_HEADER)
                .post(form)
                .build()

            httpClient.newCall(changeReq).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Яндекс отклонил изменение плейлиста (${response.code})")
                }
            }
            yandexTracks.size
        }
    }

    suspend fun searchTracks(token: String?, query: String): Result<List<Track>> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "$BASE_URL/search".toHttpUrl().newBuilder()
                .addQueryParameter("text", query)
                .addQueryParameter("type", "track")
                .addQueryParameter("page", "0")
                .addQueryParameter("nocorrect", "false")
                .build()

            val builder = Request.Builder()
                .url(url)
                .header("Accept-Language", "ru")
                .header("X-Yandex-Music-Client", CLIENT_HEADER)
                .get()
            if (!token.isNullOrBlank()) {
                builder.header("Authorization", "OAuth $token")
            }

            fastSearchHttpClient.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return@runCatching emptyList()
                val root = JSONObject(response.body?.string().orEmpty())
                val results = root.optJSONObject("result")
                    ?.optJSONObject("tracks")
                    ?.optJSONArray("results")
                    ?: JSONArray()
                buildList {
                    for (i in 0 until results.length()) {
                        val obj = results.optJSONObject(i) ?: continue
                        parseTrackJson(obj, isLiked = false)?.let { add(it) }
                    }
                }
            }
        }
    }

    suspend fun setTrackLike(
        token: String,
        uid: String,
        yandexTrackId: String,
        liked: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val path = if (liked) "add-multiple" else "remove"
            val form = FormBody.Builder()
                .add("track-ids", yandexTrackId)
                .build()
            val request = Request.Builder()
                .url("$BASE_URL/users/$uid/likes/tracks/$path")
                .header("Authorization", "OAuth $token")
                .header("X-Yandex-Music-Client", CLIENT_HEADER)
                .post(form)
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Ошибка синхронизации лайка (${response.code})")
                }
            }
        }
    }

    data class RotorSessionResult(
        val radioSessionId: String?,
        val batchId: String?,
        val tracks: List<Track>
    )

    /**
     * Official Yandex Music Rotor v2 session initializer (`POST rotor/session/new`),
     * matching desktop 5.130.1 behavior with automatic fallback to classic station tracks.
     */
    suspend fun createRotorSession(
        token: String,
        tuning: WaveTuning,
        seedTrackId: String? = null
    ): Result<RotorSessionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val seeds = buildList {
                add(tuning.activity?.rotorStation ?: "user:onyourwave")
                tuning.character?.rotorDiversity?.takeIf { it != "default" }?.let { add("diversity:$it") }
                tuning.mood?.rotorEnergy?.takeIf { it != "all" }?.let { add("mood:$it") }
            }.distinct()

            val body = JSONObject().apply {
                put("seeds", JSONArray(seeds))
                put("includeTracksInResponse", true)
                put("allowExplicit", true)
                put("includeWaveModel", true)
            }
            val req = Request.Builder()
                .url("$BASE_URL/rotor/session/new")
                .header("Authorization", "OAuth $token")
                .header("Accept-Language", "ru")
                .header("X-Yandex-Music-Client", CLIENT_HEADER)
                .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            var sid: String? = null
            var batchId: String? = null
            var tracks: List<Track> = emptyList()

            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val res = JSONObject(resp.body?.string().orEmpty()).optJSONObject("result")
                    sid = res?.optString("radioSessionId")?.takeIf { it.isNotBlank() }
                    batchId = res?.optString("batchId")?.takeIf { it.isNotBlank() }
                    val seq = res?.optJSONArray("sequence") ?: JSONArray()
                    tracks = buildList {
                        for (i in 0 until seq.length()) {
                            val item = seq.optJSONObject(i) ?: continue
                            val trackObj = item.optJSONObject("track") ?: continue
                            parseTrackJson(trackObj, isLiked = item.optBoolean("liked", false))?.let { add(it) }
                        }
                    }
                }
            }

            if (tracks.isEmpty() && !sid.isNullOrBlank()) {
                val cleanQueue = seedTrackId?.substringBefore(":")?.takeIf { it.isNotBlank() }
                val tReq = Request.Builder()
                    .url("$BASE_URL/rotor/session/$sid/tracks")
                    .header("Authorization", "OAuth $token")
                    .header("Accept-Language", "ru")
                    .header("X-Yandex-Music-Client", CLIENT_HEADER)
                    .post(
                        JSONObject().apply {
                            put("queue", JSONArray(listOfNotNull(cleanQueue)))
                        }.toString().toRequestBody(JSON_MEDIA_TYPE)
                    )
                    .build()
                httpClient.newCall(tReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val res = JSONObject(resp.body?.string().orEmpty()).optJSONObject("result")
                        batchId = res?.optString("batchId")?.takeIf { it.isNotBlank() } ?: batchId
                        val seq = res?.optJSONArray("sequence") ?: JSONArray()
                        tracks = buildList {
                            for (i in 0 until seq.length()) {
                                val item = seq.optJSONObject(i) ?: continue
                                val trackObj = item.optJSONObject("track") ?: continue
                                parseTrackJson(trackObj, isLiked = item.optBoolean("liked", false))?.let { add(it) }
                            }
                        }
                    }
                }
            }

            if (tracks.isEmpty()) {
                tracks = fetchRotorWaveTracks(token, tuning, seedTrackId).getOrDefault(emptyList())
            }
            RotorSessionResult(sid, batchId, tracks)
        }
    }

    /**
     * Fetches personalized tracks from Yandex Music Rotor ("Моя волна") with optional
     * diversity (character), moodEnergy, and activity station parameters.
     */
    suspend fun fetchRotorWaveTracks(
        token: String,
        tuning: WaveTuning,
        queueTrackId: String? = null
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        runCatching {
            val primaryStation = tuning.activity?.rotorStation ?: "user:onyourwave"
            val stationsToTry = listOf(primaryStation, "user:onyourwave").distinct()
            val cleanQueueId = queueTrackId?.substringBefore(":")?.takeIf { it.isNotBlank() }

            var lastErrorCode: Int? = null
            for (stationId in stationsToTry) {
                // Apply Rotor settings2 for user:onyourwave when character or mood is selected
                if (stationId == "user:onyourwave" && (tuning.character != null || tuning.mood != null)) {
                    val settingsJson = JSONObject().apply {
                        put("diversity", tuning.character?.rotorDiversity ?: "default")
                        put("moodEnergy", tuning.mood?.rotorEnergy ?: "all")
                        put("language", "any")
                    }
                    val settingsReq = Request.Builder()
                        .url("$BASE_URL/rotor/station/$stationId/settings2")
                        .header("Authorization", "OAuth $token")
                        .header("X-Yandex-Music-Client", CLIENT_HEADER)
                        .post(settingsJson.toString().toRequestBody(JSON_MEDIA_TYPE))
                        .build()
                    runCatching { httpClient.newCall(settingsReq).execute().close() }
                }

                val url = buildString {
                    append("$BASE_URL/rotor/station/$stationId/tracks?settings2=true")
                    if (cleanQueueId != null) {
                        append("&queue=")
                        append(cleanQueueId)
                    }
                }
                val tracksReq = Request.Builder()
                    .url(url)
                    .header("Authorization", "OAuth $token")
                    .header("Accept-Language", "ru")
                    .header("X-Yandex-Music-Client", CLIENT_HEADER)
                    .get()
                    .build()

                val batch = httpClient.newCall(tracksReq).execute().use { response ->
                    if (!response.isSuccessful) {
                        lastErrorCode = response.code
                        emptyList()
                    } else {
                        val root = JSONObject(response.body?.string().orEmpty())
                        val sequence = root.optJSONObject("result")?.optJSONArray("sequence") ?: JSONArray()
                        buildList {
                            for (i in 0 until sequence.length()) {
                                val item = sequence.optJSONObject(i) ?: continue
                                val trackObj = item.optJSONObject("track") ?: continue
                                val liked = item.optBoolean("liked", false)
                                parseTrackJson(trackObj, isLiked = liked)?.let { add(it) }
                            }
                        }
                    }
                }
                if (batch.isNotEmpty()) {
                    return@runCatching batch
                }
            }
            if (lastErrorCode != null) {
                throw IllegalStateException("Поток Яндекс Музыки недоступен ($lastErrorCode)")
            }
            emptyList()
        }
    }

    /**
     * Fetches the live Yandex Music Chart (top tracks), falling back across landing3 chart endpoints.
     * Throws [YandexGeoBlockedException] on HTTP 451 regional blocks.
     */
    suspend fun fetchChartTracks(
        token: String?,
        likedIds: Set<String> = emptySet()
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        runCatching {
            val endpoints = listOf(
                "$BASE_URL/landing3/chart",
                "$BASE_URL/landing3?blocks=chart",
                "$BASE_URL/landing3/chart/world"
            )
            for (endpoint in endpoints) {
                val builder = Request.Builder()
                    .url(endpoint)
                    .header("Accept-Language", "ru")
                    .header("X-Yandex-Music-Client", CLIENT_HEADER)
                    .get()
                if (!token.isNullOrBlank()) {
                    builder.header("Authorization", "OAuth $token")
                }

                val parsed = landingHttpClient.newCall(builder.build()).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (isGeoBlockResponse(response.code, body)) {
                        throw YandexGeoBlockedException(response.code)
                    }
                    if (!response.isSuccessful || body.isBlank()) {
                        emptyList()
                    } else {
                        val root = JSONObject(body)
                        val resultObj = root.optJSONObject("result")
                        val directTracksArr = resultObj?.optJSONObject("chart")?.optJSONArray("tracks")
                            ?: resultObj?.optJSONArray("tracks")
                        if (directTracksArr != null && directTracksArr.length() > 0) {
                            parsePlaylistTracksWithHydration(
                                tracksArr = directTracksArr,
                                token = token,
                                likedIds = likedIds,
                                maxItems = 25
                            )
                        } else {
                            extractChartTracksFromLandingBlocks(
                                blocksArr = resultObj?.optJSONArray("blocks"),
                                token = token,
                                likedIds = likedIds
                            )
                        }
                    }
                }
                if (parsed.isNotEmpty()) return@runCatching parsed
            }
            emptyList()
        }
    }

    /**
     * Fetches Yandex Music Home landing blocks ("Плейлисты для вас", "Плейлист дня",
     * editorial/new playlists, mixes, and chart) plus `/feed` personal playlists when authenticated.
     */
    suspend fun fetchHomeLanding(
        token: String?,
        likedIds: Set<String> = emptySet()
    ): Result<YandexHomeLandingData> = withContext(Dispatchers.IO) {
        runCatching {
            val personal = mutableListOf<YandexEditorialPlaylist>()
            val editorial = mutableListOf<YandexEditorialPlaylist>()
            var chartTracks: List<Track> = emptyList()
            var sawGeoBlock = false

            val landingReq = Request.Builder()
                .url("$BASE_URL/landing3?blocks=personalplaylists,promotions,new-releases,new-playlists,mixes,chart,playlists")
                .header("Accept-Language", "ru")
                .header("X-Yandex-Music-Client", CLIENT_HEADER)
                .apply {
                    if (!token.isNullOrBlank()) header("Authorization", "OAuth $token")
                }
                .get()
                .build()

            runCatching {
                landingHttpClient.newCall(landingReq).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (isGeoBlockResponse(response.code, body)) {
                        sawGeoBlock = true
                        return@use
                    }
                    if (!response.isSuccessful || body.isBlank()) return@use
                    val blocks = JSONObject(body).optJSONObject("result")?.optJSONArray("blocks")
                        ?: return@use
                    for (i in 0 until blocks.length()) {
                        val block = blocks.optJSONObject(i) ?: continue
                        val blockType = block.optNonBlankString("type")?.lowercase().orEmpty()
                        val blockTitle = block.optNonBlankString("title").orEmpty()
                        val entities = block.optJSONArray("entities") ?: continue

                        when {
                            blockType.contains("personal") -> {
                                for (j in 0 until entities.length()) {
                                    val entity = entities.optJSONObject(j) ?: continue
                                    parseEditorialPlaylistEntity(entity, blockTitle, token, likedIds)
                                        ?.let { personal.add(it) }
                                }
                            }
                            blockType == "chart" -> {
                                val parsedChart = extractChartTracksFromEntities(entities, token, likedIds)
                                if (parsedChart.isNotEmpty()) chartTracks = parsedChart
                            }
                            else -> {
                                for (j in 0 until entities.length()) {
                                    val entity = entities.optJSONObject(j) ?: continue
                                    parseEditorialPlaylistEntity(entity, blockTitle, token, likedIds)
                                        ?.let { editorial.add(it) }
                                }
                            }
                        }
                    }
                }
            }

            // Authenticated fallback: `/feed` contains `generatedPlaylists` ("Плейлист дня", "Премьера", "Дежавю", "Тайник")
            if (!sawGeoBlock && !token.isNullOrBlank() && personal.isEmpty()) {
                val feedReq = Request.Builder()
                    .url("$BASE_URL/feed")
                    .header("Authorization", "OAuth $token")
                    .header("Accept-Language", "ru")
                    .header("X-Yandex-Music-Client", CLIENT_HEADER)
                    .get()
                    .build()
                runCatching {
                    landingHttpClient.newCall(feedReq).execute().use { response ->
                        val body = response.body?.string().orEmpty()
                        if (isGeoBlockResponse(response.code, body)) {
                            sawGeoBlock = true
                            return@use
                        }
                        if (!response.isSuccessful || body.isBlank()) return@use
                        val genArr = JSONObject(body)
                            .optJSONObject("result")
                            ?.optJSONArray("generatedPlaylists")
                            ?: return@use
                        for (i in 0 until genArr.length()) {
                            val item = genArr.optJSONObject(i) ?: continue
                            val kindTag = item.optNonBlankString("type") ?: "personal"
                            val dataObj = item.optJSONObject("data") ?: continue
                            parsePlaylistObjectAsEditorial(
                                obj = dataObj,
                                kindTag = kindTag,
                                fallbackSubtitle = "Персональный плейлист",
                                token = token,
                                likedIds = likedIds
                            )?.let { personal.add(it) }
                        }
                    }
                }
            }

            if (sawGeoBlock && personal.isEmpty() && editorial.isEmpty() && chartTracks.isEmpty()) {
                throw YandexGeoBlockedException(451)
            }

            YandexHomeLandingData(
                personalPlaylists = personal.distinctBy { "${it.ownerUid}_${it.kind}" },
                editorialPlaylists = editorial.distinctBy { "${it.ownerUid}_${it.kind}" },
                chartTracks = chartTracks,
                isGeoBlocked = sawGeoBlock
            )
        }
    }

    sealed interface YandexDirectOutcome {
        data class Success(val url: String) : YandexDirectOutcome
        data class GeoBlocked(val httpCode: Int = 451) : YandexDirectOutcome
        data object Unavailable : YandexDirectOutcome
    }

    /**
     * Attempts to resolve a full direct audio stream from Yandex Music when permitted
     * by the user's account. Detects HTTP 451 regional blocks explicitly.
     */
    suspend fun resolveDirectStreamDetailed(
        token: String,
        yandexTrackId: String,
        quality: AudioQuality,
        trackDurationMs: Long = 0L
    ): YandexDirectOutcome = withContext(Dispatchers.IO) {
        runCatching {
            val infoReq = Request.Builder()
                .url("$BASE_URL/tracks/$yandexTrackId/download-info")
                .header("Authorization", "OAuth $token")
                .header("X-Yandex-Music-Client", CLIENT_HEADER)
                .get()
                .build()

            val downloadInfoUrl = fastSearchHttpClient.newCall(infoReq).execute().use { response ->
                if (response.code == 451) return@withContext YandexDirectOutcome.GeoBlocked(451)
                if (!response.isSuccessful) return@withContext YandexDirectOutcome.Unavailable
                val root = JSONObject(response.body?.string().orEmpty())
                val items = root.optJSONArray("result") ?: return@withContext YandexDirectOutcome.Unavailable
                var bestUrl: String? = null
                var bestDelta = Int.MAX_VALUE
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    val preview = item.optBoolean("preview", false)
                    if (preview) continue
                    val bitrate = item.optInt("bitrateInKbps", 192)
                    val url = item.optString("downloadInfoUrl").takeIf { it.startsWith("https://") }
                        ?: continue
                    val delta = kotlin.math.abs(bitrate - quality.targetBitrateKbps)
                    if (delta < bestDelta) {
                        bestDelta = delta
                        bestUrl = url
                    }
                }
                bestUrl
            } ?: return@withContext YandexDirectOutcome.Unavailable

            val xmlReq = Request.Builder()
                .url(downloadInfoUrl)
                .header("Authorization", "OAuth $token")
                .get()
                .build()

            val streamUrl = fastSearchHttpClient.newCall(xmlReq).execute().use { response ->
                if (response.code == 451) return@withContext YandexDirectOutcome.GeoBlocked(451)
                if (!response.isSuccessful) return@withContext YandexDirectOutcome.Unavailable
                val xml = response.body?.string().orEmpty()
                val host = extractXmlTag(xml, "host") ?: return@withContext YandexDirectOutcome.Unavailable
                val path = extractXmlTag(xml, "path") ?: return@withContext YandexDirectOutcome.Unavailable
                val ts = extractXmlTag(xml, "ts") ?: return@withContext YandexDirectOutcome.Unavailable
                val s = extractXmlTag(xml, "s") ?: return@withContext YandexDirectOutcome.Unavailable
                val cleanPath = path.removePrefix("/")
                val sign = md5Hex(YANDEX_SIGN_SALT + cleanPath + s)
                "https://$host/get-mp3/$sign/$ts$path"
            }

            // Guard against 30-second Yandex preview clips returned without Plus
            val contentLength = if (trackDurationMs >= 65_000L) {
                runCatching {
                    val headReq = Request.Builder()
                        .url(streamUrl)
                        .header("Authorization", "OAuth $token")
                        .head()
                        .build()
                    fastSearchHttpClient.newCall(headReq).execute().use { headResp ->
                        headResp.header("Content-Length")?.toLongOrNull() ?: 0L
                    }
                }.getOrDefault(0L)
            } else 0L
            if (contentLength > 0L) {
                val minExpectedForDuration = if (trackDurationMs >= 65_000L) (trackDurationMs / 1000L) * 7_500L else 0L
                if (contentLength < 1_050_000L || contentLength < minExpectedForDuration) {
                    return@withContext YandexDirectOutcome.Unavailable
                }
            }
            YandexDirectOutcome.Success(streamUrl)
        }.getOrDefault(YandexDirectOutcome.Unavailable)
    }

    suspend fun resolveDirectStreamUrl(
        token: String,
        yandexTrackId: String,
        quality: AudioQuality
    ): String? = when (val res = resolveDirectStreamDetailed(token, yandexTrackId, quality)) {
        is YandexDirectOutcome.Success -> res.url
        else -> null
    }

    private suspend fun parsePlaylistTracksWithHydration(
        tracksArr: JSONArray,
        token: String?,
        likedIds: Set<String>,
        maxItems: Int = tracksArr.length()
    ): List<Track> {
        val count = tracksArr.length().coerceAtMost(maxItems)
        if (count == 0) return emptyList()

        val orderedSlots = ArrayList<Pair<String?, Track?>>(count)
        val missingIds = ArrayList<String>()

        for (i in 0 until count) {
            val wrapper = tracksArr.optJSONObject(i) ?: continue
            val trackObj = wrapper.optJSONObject("track") ?: wrapper
            val rawId = trackObj.optNonBlankString("id") ?: wrapper.optNonBlankString("id")
            val parsed = parseTrackJson(trackObj, isLiked = rawId != null && rawId in likedIds)
            if (parsed != null) {
                orderedSlots.add(rawId to parsed)
            } else if (rawId != null) {
                val albumId = trackObj.optNonBlankString("albumId")
                    ?: wrapper.optNonBlankString("albumId")
                val idPair = if (albumId != null) "$rawId:$albumId" else rawId
                missingIds.add(idPair)
                orderedSlots.add(rawId to null)
            }
        }

        if (missingIds.isEmpty()) {
            return orderedSlots.mapNotNull { it.second }
        }

        val hydratedMap = fetchTracksByIdsInternal(
            token = token,
            trackIds = missingIds.take(100),
            likedIds = likedIds
        ).getOrDefault(emptyList())
            .associateBy { it.yandexId }

        return orderedSlots.mapNotNull { (rawId, parsed) ->
            parsed ?: rawId?.let { hydratedMap[it] }
        }
    }

    private suspend fun extractChartTracksFromLandingBlocks(
        blocksArr: JSONArray?,
        token: String?,
        likedIds: Set<String>
    ): List<Track> {
        if (blocksArr == null) return emptyList()
        for (i in 0 until blocksArr.length()) {
            val block = blocksArr.optJSONObject(i) ?: continue
            if (block.optNonBlankString("type")?.equals("chart", ignoreCase = true) == true) {
                val entities = block.optJSONArray("entities") ?: continue
                val tracks = extractChartTracksFromEntities(entities, token, likedIds)
                if (tracks.isNotEmpty()) return tracks
            }
        }
        return emptyList()
    }

    private suspend fun extractChartTracksFromEntities(
        entities: JSONArray,
        token: String?,
        likedIds: Set<String>
    ): List<Track> {
        val flattened = JSONArray()
        for (i in 0 until entities.length().coerceAtMost(25)) {
            val entity = entities.optJSONObject(i) ?: continue
            val data = entity.optJSONObject("data") ?: entity
            val trackWrapper = data.optJSONObject("track") ?: data
            flattened.put(trackWrapper)
        }
        return parsePlaylistTracksWithHydration(flattened, token = token, likedIds = likedIds)
    }

    private suspend fun parseEditorialPlaylistEntity(
        entity: JSONObject,
        blockTitle: String,
        token: String?,
        likedIds: Set<String>
    ): YandexEditorialPlaylist? {
        val rawData = entity.optJSONObject("data") ?: return null
        val playlistObj = rawData.optJSONObject("data") ?: rawData
        val kindTag = rawData.optNonBlankString("type")
            ?: playlistObj.optNonBlankString("generatedPlaylistType")
            ?: entity.optNonBlankString("type")
            ?: "editorial"

        parsePlaylistObjectAsEditorial(
            obj = playlistObj,
            kindTag = kindTag,
            fallbackSubtitle = blockTitle.ifBlank { "Подборка Яндекс Музыки" },
            token = token,
            likedIds = likedIds
        )?.let { return it }

        // Handle promotion / mix entities that carry a playlist URL instead of owner/kind
        val url = rawData.optNonBlankString("url") ?: playlistObj.optNonBlankString("url")
        if (url != null) {
            val match = Regex("""/users/([^/?#]+)/playlists/(\d+)""").find(url)
            if (match != null) {
                val ownerUid = match.groupValues[1]
                val kind = match.groupValues[2].toLongOrNull() ?: return null
                val title = rawData.optNonBlankString("title")
                    ?: playlistObj.optNonBlankString("title")
                    ?: return null
                val subtitle = rawData.optNonBlankString("subtitle")
                    ?: blockTitle.ifBlank { "Подборка дня" }
                val coverUri = extractPlaylistCoverUri(rawData)
                    ?: rawData.optNonBlankString("imageUrl")
                return YandexEditorialPlaylist(
                    id = "ym_${ownerUid}_$kind",
                    ownerUid = ownerUid,
                    kind = kind,
                    title = title,
                    subtitle = subtitle,
                    description = rawData.optNonBlankString("description").orEmpty(),
                    coverUrl = formatCoverUrl(coverUri),
                    kindTag = kindTag
                )
            }
        }
        return null
    }

    private suspend fun parsePlaylistObjectAsEditorial(
        obj: JSONObject,
        kindTag: String,
        fallbackSubtitle: String,
        token: String?,
        likedIds: Set<String>
    ): YandexEditorialPlaylist? {
        val kind = obj.optLong("kind", -1L)
        if (kind < 0L) return null
        val ownerObj = obj.optJSONObject("owner")
        val ownerUid = ownerObj?.optNonBlankString("uid")
            ?: ownerObj?.optNonBlankString("login")
            ?: return null
        val title = obj.optNonBlankString("title") ?: return null
        val desc = obj.optNonBlankString("description").orEmpty()
        val subtitle = desc.takeIf { it.isNotBlank() } ?: fallbackSubtitle
        val coverUri = extractPlaylistCoverUri(obj)
        val tracksArr = obj.optJSONArray("tracks")
        val tracks = if (tracksArr != null && tracksArr.length() > 0) {
            parsePlaylistTracksWithHydration(tracksArr, token = token, likedIds = likedIds, maxItems = 40)
        } else {
            emptyList()
        }
        val count = obj.optInt("trackCount", tracks.size).coerceAtLeast(tracks.size)
        return YandexEditorialPlaylist(
            id = "ym_${ownerUid}_$kind",
            ownerUid = ownerUid,
            kind = kind,
            title = title,
            subtitle = subtitle,
            description = desc,
            coverUrl = formatCoverUrl(coverUri) ?: tracks.firstOrNull()?.coverUrl,
            kindTag = kindTag,
            trackCount = count,
            tracks = tracks
        )
    }

    private fun extractPlaylistCoverUri(obj: JSONObject): String? {
        val coverObj = obj.optJSONObject("cover")
        val coverUri = coverObj?.optNonBlankString("uri")
            ?: coverObj?.optJSONArray("itemsUri")?.optString(0)?.takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optNonBlankString("coverUri")
            ?: obj.optNonBlankString("ogImage")
        return coverUri
    }

    private fun isGeoBlockResponse(code: Int, body: String): Boolean {
        if (code == 451) return true
        val lower = body.lowercase()
        if (code == 403 && (lower.contains("451") || lower.contains("region") || lower.contains("country"))) {
            return true
        }
        return lower.contains("unavailable for legal reasons") ||
            lower.contains("недоступно в вашей стране") ||
            lower.contains("ограничено в вашем регионе")
    }

    private fun JSONObject.optNonBlankString(key: String): String? {
        if (isNull(key)) return null
        return optString(key).trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    private fun parseTrackJson(obj: JSONObject, isLiked: Boolean): Track? {
        val rawId = obj.optNonBlankString("id") ?: return null
        val title = obj.optNonBlankString("title") ?: return null
        val version = obj.optNonBlankString("version")
        val fullTitle = if (version != null && !title.contains(version, ignoreCase = true)) {
            "$title ($version)"
        } else {
            title
        }

        val artistsArr = obj.optJSONArray("artists")
        val artist = buildString {
            if (artistsArr != null) {
                for (i in 0 until artistsArr.length()) {
                    val name = artistsArr.optJSONObject(i)?.optNonBlankString("name")
                    if (name != null) {
                        if (isNotEmpty()) append(", ")
                        append(name)
                    }
                }
            }
        }.ifBlank { "Неизвестный исполнитель" }

        val albumsArr = obj.optJSONArray("albums")
        val firstAlbum = albumsArr?.optJSONObject(0)
        val albumTitle = firstAlbum?.optNonBlankString("title").orEmpty()
        val coverUri = obj.optNonBlankString("coverUri")
            ?: firstAlbum?.optNonBlankString("coverUri")
            ?: obj.optNonBlankString("ogImage")

        val durationMs = obj.optLong("durationMs", 0L)

        return Track(
            id = "ym_$rawId",
            yandexId = rawId,
            title = fullTitle,
            artist = artist,
            album = albumTitle,
            durationMs = durationMs,
            coverUrl = formatCoverUrl(coverUri),
            isLiked = isLiked,
            source = "YANDEX"
        )
    }

    private fun formatCoverUrl(uri: String?): String? {
        if (uri.isNullOrBlank()) return null
        val normalized = if (uri.startsWith("http://") || uri.startsWith("https://")) {
            uri.replace("http://", "https://")
        } else {
            "https://${uri.removePrefix("//")}"
        }
        return normalized.replace("%%", "1000x1000")
    }

    private fun extractXmlTag(xml: String, tag: String): String? {
        val regex = Regex("<$tag>([^<]+)</$tag>")
        return regex.find(xml)?.groupValues?.getOrNull(1)?.trim()
    }

    private fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val BASE_URL = "https://api.music.yandex.net"
        private const val CLIENT_HEADER = "YandexMusicAndroid/24023621"
        private const val YANDEX_SIGN_SALT = "XGRlBW9FXlekgbPrRHuSiA"
        const val OAUTH_WEB_URL =
            "https://oauth.yandex.ru/authorize?response_type=token&client_id=23cabbbdc6cd418abb4b39c32c41195d"
    }
}
