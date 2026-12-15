package com.example

import androidx.compose.ui.graphics.Color
import com.example.data.local.parseLrc
import com.example.data.network.LrclibClient
import com.example.data.network.MultiSourceAudioClient
import com.example.ui.screens.buildKaraokeAnnotatedString
import com.example.ui.screens.estimatePlainLineTimings
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class ExampleUnitTest {
    @Test
    fun lyricsScore_rejectsWrongArtistEvenWithExactTitle() {
        val wrongScore = LrclibClient.computeLyricsMatchScore(
            candArtist = "\$kinnykk, exploy",
            candTitle = "пропал",
            targetArtist = "восьмойгрех",
            targetTitle = "пропал"
        )
        assertEquals(0, wrongScore)

        val rightScore = LrclibClient.computeLyricsMatchScore(
            candArtist = "восьмойгрех",
            candTitle = "пропал",
            targetArtist = "восьмойгрех",
            targetTitle = "пропал"
        )
        assertTrue("Expected positive score for matching artist+title", rightScore >= 90)
    }

    @Test
    fun lyricsScore_matchesCyrillicAndTransliteratedArtist() {
        val translitScore = LrclibClient.computeLyricsMatchScore(
            candArtist = "vosmoygrekh",
            candTitle = "пропал",
            targetArtist = "восьмойгрех",
            targetTitle = "пропал"
        )
        assertTrue("Expected match via transliteration or token overlap, got $translitScore", translitScore >= 60)
    }

    @Test
    fun lyricsCacheValidation_detectsPaywallAndGeniusBanner() {
        assertTrue(
            LrclibClient.isYandexPaywallText(
                "[00:01.00] Подключите подписку на Плюс, чтобы видеть тексты песен"
            )
        )
        assertTrue(
            LrclibClient.isStaleBadLyricsCache(
                syncedRaw = "[00:01.00] Подключите подписку на Плюс, чтобы видеть тексты песен",
                plainLyrics = null
            )
        )
        assertTrue(
            LrclibClient.isStaleBadLyricsCache(
                syncedRaw = null,
                plainLyrics = "1 ContributorПазл (Puzzle) Lyrics\n[Куплет]"
            )
        )
        assertFalse(
            LrclibClient.isStaleBadLyricsCache(
                syncedRaw = "[00:12.34] Пятый на неделе",
                plainLyrics = "Пятый на неделе\nМальчик пропал"
            )
        )
    }

    @Test
    fun geniusHtmlExtractor_stripsExcludedHeaderAndPreservesNestedVerses() {
        val html = """
            <div data-lyrics-container="true" class="Lyrics__Container-sc">
                <div data-exclude-from-selection="true"><div>1 ContributorПазл Lyrics</div></div>
                <div>[Преддроп]<br/>Ля-ля-ля<br/>Пазл, пазл, пазл</div>
            </div>
        """.trimIndent()
        val client = LrclibClient(OkHttpClient())
        val extracted = client.extractGeniusHtmlLyrics(html)
        assertNotNull(extracted)
        assertFalse(extracted!!.contains("Contributor"))
        assertTrue(extracted.contains("[Преддроп]"))
        assertTrue(extracted.contains("Пазл, пазл, пазл"))
    }

    @Test
    fun audioCandidateScore_hardRejectsWrongArtist() {
        val wrongArtistScore = MultiSourceAudioClient.scoreCandidate(
            candTitle = "пропал",
            candArtist = "\$kinnykk, exploy",
            candDurationMs = 155_000L,
            targetTitle = "пропал",
            cleanTitle = "пропал",
            cleanArtist = "восьмойгрех",
            targetDurationMs = 155_000L
        )
        assertEquals(-500, wrongArtistScore)

        val validScore = MultiSourceAudioClient.scoreCandidate(
            candTitle = "пропал",
            candArtist = "восьмойгрех",
            candDurationMs = 156_000L,
            targetTitle = "пропал",
            cleanTitle = "пропал",
            cleanArtist = "восьмойгрех",
            targetDurationMs = 155_000L
        )
        assertTrue("Expected positive valid score, got $validScore", validScore >= 180)
    }

    @Test
    fun lyricsRace_returnsSyncedImmediatelyWithoutHangingOnSlowProvider() = runBlocking {
        val client = LrclibClient(OkHttpClient())
        val result = withTimeout(1_500L) {
            client.raceLyricsProviders(
                timeoutMs = 5_000L,
                plainGraceMs = 800L,
                tasks = listOf(
                    {
                        delay(15_000L)
                        null
                    },
                    {
                        delay(40L)
                        LrclibClient.LrcPayload(
                            syncedLyrics = "[00:05.00] Line one\n[00:10.00] Line two",
                            plainLyrics = "Line one\nLine two",
                            instrumental = false,
                            durationSec = 180
                        )
                    }
                )
            )
        }
        assertNotNull(result)
        assertTrue(result!!.syncedLyrics!!.contains("[00:05.00] Line one"))
    }

    @Test
    fun lyricsRace_fallsBackToPlainWhenSyncedIsBlockedAndCancelsHangingHttpSocket() = runBlocking {
        val server = ServerSocket(0)
        val port = server.localPort
        val hangingAccepted = CountDownLatch(1)
        val serverThread = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    socket.use { s ->
                        val reader = s.getInputStream().bufferedReader()
                        val reqLine = reader.readLine().orEmpty()
                        while (true) {
                            val line = reader.readLine()
                            if (line.isNullOrEmpty()) break
                        }
                        if (reqLine.contains("/hang")) {
                            hangingAccepted.countDown()
                            runCatching { Thread.sleep(15_000L) }
                        } else {
                            val body = "Plain lyrics line 1\nPlain lyrics line 2\nPlain lyrics line 3"
                            val bytes = body.toByteArray(Charsets.UTF_8)
                            val out = s.getOutputStream()
                            out.write("HTTP/1.1 200 OK\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            out.write(bytes)
                            out.flush()
                        }
                    }
                }
            }
        }
        try {
            val client = LrclibClient(OkHttpClient())
            val startMs = System.currentTimeMillis()
            val result = withTimeout(2_000L) {
                client.raceLyricsProviders(
                    timeoutMs = 5_000L,
                    plainGraceMs = 250L,
                    tasks = listOf(
                        {
                            val req = Request.Builder().url("http://127.0.0.1:$port/hang").build()
                            client.executeHttpGet(req)
                            null
                        },
                        {
                            val req = Request.Builder().url("http://127.0.0.1:$port/plain").build()
                            val body = client.executeHttpGet(req)
                            body?.let {
                                LrclibClient.LrcPayload(
                                    syncedLyrics = null,
                                    plainLyrics = it,
                                    instrumental = false,
                                    durationSec = 180
                                )
                            }
                        }
                    )
                )
            }
            val elapsedMs = System.currentTimeMillis() - startMs
            assertTrue("Expected hanging socket to connect", hangingAccepted.await(1, TimeUnit.SECONDS))
            assertNotNull(result)
            assertEquals("Plain lyrics line 1\nPlain lyrics line 2\nPlain lyrics line 3", result!!.plainLyrics)
            assertTrue("Race should finish quickly after plainGraceMs, took ${elapsedMs}ms", elapsedMs < 1_500L)
        } finally {
            server.close()
            serverThread.interrupt()
        }
    }

    @Test
    fun plainLyricsTimings_assignsMonotonicClickableTimecodesSkippingHeaders() {
        val raw = """
            [Куплет 1]
            Первая строка текста

            [Припев]
            Вторая строка припева
            Третья строка финал
        """.trimIndent()
        val timed = estimatePlainLineTimings(raw, durationMs = 100_000L)
        assertNull(timed.first { it.text.contains("Куплет") }.estimatedTimeMs)
        val firstLineMs = timed.first { it.text.contains("Первая") }.estimatedTimeMs!!
        val secondLineMs = timed.first { it.text.contains("Вторая") }.estimatedTimeMs!!
        val thirdLineMs = timed.first { it.text.contains("Третья") }.estimatedTimeMs!!
        assertTrue(firstLineMs in 5_000L..10_000L)
        assertTrue(secondLineMs > firstLineMs)
        assertTrue(thirdLineMs > secondLineMs)
        assertTrue(thirdLineMs <= 95_000L)
    }

    @Test
    fun landscapeDockSnap_snapsToTopRightBottomLeftAndIgnoresSmallJitter() {
        assertEquals(DockEdge.RIGHT, resolveDockEdgeFromDrag(dx = 120f, dy = 20f, currentEdge = DockEdge.BOTTOM))
        assertEquals(DockEdge.LEFT, resolveDockEdgeFromDrag(dx = -110f, dy = -15f, currentEdge = DockEdge.BOTTOM))
        assertEquals(DockEdge.TOP, resolveDockEdgeFromDrag(dx = 10f, dy = -95f, currentEdge = DockEdge.BOTTOM))
        assertEquals(DockEdge.BOTTOM, resolveDockEdgeFromDrag(dx = 12f, dy = 140f, currentEdge = DockEdge.TOP))
        assertEquals(DockEdge.RIGHT, resolveDockEdgeFromDrag(dx = 10f, dy = -12f, currentEdge = DockEdge.RIGHT))
    }

    @Test
    fun parseLrc_parsesEnhancedWordTimestampsCleanly() {
        val raw = "[00:05.00] <00:05.00> Пятый <00:05.50> на <00:06.10> неделе\n[00:08.00] Мальчик пропал"
        val parsed = parseLrc(raw)
        assertEquals(2, parsed.size)
        assertEquals("Пятый на неделе", parsed[0].text)
        assertEquals(3, parsed[0].words.size)
        assertEquals(5_000L, parsed[0].words[0].timeMs)
        assertEquals("Пятый", parsed[0].words[0].text)
        assertEquals(5_500L, parsed[0].words[1].timeMs)
        assertEquals(6_100L, parsed[0].words[2].timeMs)
        assertTrue(parsed[1].words.isEmpty())
    }

    @Test
    fun karaokeAnnotatedString_highlightsWordsProgressively() {
        val raw = "[00:10.00] Один два три"
        val line = parseLrc(raw).first()
        val annotatedMid = buildKaraokeAnnotatedString(
            text = line.text,
            words = line.words,
            lineStartMs = 10_000L,
            lineEndMs = 13_000L,
            positionMs = 11_600L,
            highlightColor = Color.White,
            accentColor = Color.Red,
            dimColor = Color.Gray
        )
        assertEquals("Один два три", annotatedMid.text)
        assertEquals(3, annotatedMid.spanStyles.size)
        assertEquals(Color.White, annotatedMid.spanStyles[0].item.color)
        assertEquals(Color.Red, annotatedMid.spanStyles[1].item.color)
        assertEquals(Color.Gray, annotatedMid.spanStyles[2].item.color)
    }
}
