package mextensionserver.impl

import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import mextensionserver.model.ChapterData
import mextensionserver.model.EpisodeData
import mextensionserver.model.JChapter
import mextensionserver.model.JManga
import mextensionserver.model.MangaData
import mextensionserver.model.toJChapter
import mextensionserver.model.toJManga
import okhttp3.OkHttpClient
import rx.Observable
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

class TachiyomiXCompatibilityTest {
    @AfterTest
    fun clearMetadataCache() {
        MihonMetadataCache.clear()
    }

    @Test
    fun `TachiyomiX 1_7 models retain metadata and expose lists to legacy clients`() {
        val manga =
            newManga("Title").apply {
                genres = listOf("Mystery", "Adventure")
                banner = "banner.jpg"
                readingMode = SManga.ReadingMode.LongStrip
                contentRating = SManga.ContentRating.Teen
                trackers = mapOf(SManga.Tracker.AniList to "123")
            }
        val chapter =
            newChapter("Chapter").apply {
                scanlators = listOf("A", "B")
                thumbnail = SChapter.Thumbnail("cover.jpg", 1.5)
                hasMusic = true
            }
        val copy = newManga("Title").apply { copyFrom(manga) }
        val chapterCopy = SChapter.create().apply { copyFrom(chapter) }
        assertEquals("Mystery, Adventure", copy.toJManga().genre)
        assertEquals(manga.trackers, copy.trackers)
        assertEquals(manga.contentRating, copy.contentRating)
        assertEquals(manga.readingMode, copy.readingMode)
        assertEquals(manga.banner, copy.banner)
        assertEquals("A, B", chapterCopy.toJChapter().scanlator)
        assertTrue(chapterCopy.hasMusic)
        assertEquals(1.5, chapterCopy.thumbnail?.aspectRatio)
    }

    @Test
    @OptIn(ExperimentalTime::class)
    fun `Keiyoushi manga and chapter mapper metadata survives a copy`() {
        // Detail and page requests reconstruct partial models from a URL.
        // The APK reads stats unconditionally, even when no counts are known.
        assertEquals(SManga.Stats(null, null, null), SManga.create().stats)
        assertEquals(SChapter.Stats(null, null), SChapter.create().stats)
        val manga =
            newManga("Title").apply {
                altTitles = listOf("Other")
                language = "en"
                originalLanguage = "ja"
                rating = SManga.Rating(85, null)
                externalLinks = listOf(SManga.ExternalLink(null, "https://example.test", "ja"))
                extraInfo = listOf(SManga.ExtraInfo("Publisher", "Test"))
                stats = SManga.Stats(36, 4, null)
            }
        val copy = SManga.create().apply { copyFrom(manga) }
        assertEquals(manga.altTitles, copy.altTitles)
        assertEquals(manga.language, copy.language)
        assertEquals(manga.originalLanguage, copy.originalLanguage)
        assertEquals(manga.rating, copy.rating)
        assertEquals(manga.externalLinks, copy.externalLinks)
        assertEquals(manga.extraInfo, copy.extraInfo)
        assertEquals(manga.stats, copy.stats)

        val chapter =
            newChapter("Story").apply {
                number = "4.5"
                volume = "1"
                language = "ja"
                note = "Extra"
                contentAccess = SChapter.ContentAccess.Scheduled(Instant.fromEpochMilliseconds(1234))
                stats = SChapter.Stats(null, 10)
            }
        val chapterCopy = SChapter.create()
        assertEquals(SChapter.ContentAccess.Open, chapterCopy.contentAccess)
        chapterCopy.copyFrom(chapter)
        assertEquals(chapter.number, chapterCopy.number)
        assertEquals(chapter.volume, chapterCopy.volume)
        assertEquals(chapter.language, chapterCopy.language)
        assertEquals(chapter.note, chapterCopy.note)
        assertEquals(chapter.contentAccess, chapterCopy.contentAccess)
        assertEquals(chapter.stats, chapterCopy.stats)
    }

    @Test
    @OptIn(ExperimentalTime::class)
    fun `the chapter response preserves Keiyoushi lock markers for legacy clients`() {
        val chapter = newChapter("Story")
        assertEquals("Story", chapter.toJChapter().name)
        chapter.contentAccess = SChapter.ContentAccess.Unlocked
        assertEquals("Story", chapter.toJChapter().name)
        chapter.contentAccess = SChapter.ContentAccess.Locked
        assertEquals("🔒Story", chapter.toJChapter().name)
        chapter.contentAccess = SChapter.ContentAccess.Scheduled(Instant.fromEpochMilliseconds(1234))
        assertEquals("🔒Story", chapter.toJChapter().name)
        chapter.name = "🔒 Story"
        assertEquals("🔒 Story", chapter.toJChapter().name)
    }

    @Test
    fun `chapter requests preserve numeric values and distinguish unknown from absent numbers`() {
        val method =
            MihonInvoker::class.java.getDeclaredMethod(
                "toSChapter",
                ChapterData::class.java,
                Source::class.java,
            )
        method.isAccessible = true
        val source = NativeSource()
        val cases = listOf(null to null, -2f to null, -1f to "nan", 0f to "0", 1f to "1", 4.5f to "4.5")
        for ((legacy, expected) in cases) {
            val data = ChapterData(url = "/chapter", chapter_number = legacy)
            val chapter = method.invoke(MihonInvoker, data, source) as SChapter
            assertEquals(expected, chapter.number)
            assertEquals(legacy ?: 0f, chapter.toJChapter().chapter_number)
        }
    }

    @Test
    fun `lazy updates evaluate only the requested result and keep 1_6 getters`() =
        runBlocking {
            val manga = newManga("Title")
            val update = SMangaUpdate({ manga }, { error("unrequested chapters") }, { error("unrequested related") })
            assertSame(manga, update.manga())
            val legacy =
                SMangaUpdate::class.java.methods.single {
                    it.name == "getManga" && it.returnType == SManga::class.java
                }
            assertSame(manga, legacy.invoke(update))
        }

    @Test
    fun `details endpoint uses native combined update API`() {
        val source = NativeSource()

        val result = invokeDetails(source)

        assertEquals("Updated title", result.title)
        assertEquals(listOf(UpdateRequest(fetchDetails = true, fetchChapters = false)), source.requests)
    }

    @Test
    fun `chapters endpoint uses native combined update API`() {
        val source = NativeSource()

        val result = invokeChapters(source)

        assertEquals(listOf("Chapter 1"), result.map(JChapter::name))
        assertEquals(listOf(UpdateRequest(fetchDetails = false, fetchChapters = true)), source.requests)
    }

    @Test
    fun `legacy catalogue source falls back to split APIs`() =
        runBlocking {
            val source = LegacySource()
            val manga = newManga("Original title")
            val existingChapters = listOf(newChapter("Existing chapter"))

            val details =
                source.getMangaUpdate(
                    manga = manga,
                    chapters = existingChapters,
                    fetchDetails = true,
                    fetchChapters = false,
                )
            val chapters =
                source.getMangaUpdate(
                    manga = manga,
                    chapters = existingChapters,
                    fetchDetails = false,
                    fetchChapters = true,
                )

            assertEquals("Legacy details", details.manga().title)
            assertSame(existingChapters, details.chapters())
            assertSame(manga, chapters.manga())
            assertEquals(listOf("Legacy chapter"), chapters.chapters().map(SChapter::name))
            assertEquals(1, source.detailsRequests)
            assertEquals(1, source.chapterRequests)
        }

    @Test
    fun `manga and chapter models retain 1_6 memo metadata`() {
        val memo = buildJsonObject { put("token", JsonPrimitive("value")) }
        val manga = newManga("Title").apply { this.memo = memo }
        val chapter = newChapter("Chapter").apply { this.memo = memo }

        assertSame(memo, manga.memo)
        assertSame(memo, chapter.memo)
    }

    @Test
    fun `memo metadata survives stateless bridge models`() {
        val source = NativeSource()
        val memo = buildJsonObject { put("id", JsonPrimitive(42)) }
        val originalManga = newManga("Title").apply { this.memo = memo }
        val originalChapter = newChapter("Chapter").apply { this.memo = memo }
        val restoredManga = newManga("Title")
        val restoredChapter = newChapter("Chapter")

        MihonMetadataCache.remember(source, originalManga)
        MihonMetadataCache.remember(source, originalChapter)
        MihonMetadataCache.restore(source, restoredManga)
        MihonMetadataCache.restore(source, restoredChapter)

        assertSame(memo, restoredManga.memo)
        assertSame(memo, restoredChapter.memo)
    }

    @Test
    fun `legacy anime source uses getVideoList without calling getHosterList`() {
        val source = LegacyAnimeSource()
        val videos = invokeVideos(source)

        assertEquals(1, source.videoListCalls)
        assertEquals(1, videos.size)
        assertEquals("1080p", videos.first().quality)
        assertEquals("https://cdn.example.com/legacy.mp4", videos.first().url)
    }

    @Test
    fun `lib 16 anime source resolves hosters, prefixes hoster name and sorts preferred first`() {
        // Without the video proxy, lazy videos are resolved at once.
        MihonVideoProxy.configure(0)
        val source = Lib16AnimeSource()
        val videos = invokeVideos(source)

        assertEquals(2, videos.size)
        assertEquals("Sendvid - 1080p", videos[0].quality)
        assertEquals("https://cdn.example.com/sendvid-resolved.m3u8", videos[0].url)
        assertEquals("Vidmoly - 720p", videos[1].quality)
        assertEquals("https://cdn.example.com/vidmoly.mp4", videos[1].url)
    }

    @Test
    fun `lib 16 lazy videos wait for the player while the proxy runs`() {
        MihonVideoProxy.configure(45679)
        try {
            val source = Lib16AnimeSource()
            val videos = invokeVideos(source)

            assertEquals(0, source.resolveCalls)
            assertEquals("Sendvid - 1080p", videos[0].quality)
            assertTrue(videos[0].videoUrl!!.startsWith("http://127.0.0.1:45679/video/"))
            assertEquals("https://cdn.example.com/vidmoly.mp4", videos[1].videoUrl)
        } finally {
            MihonVideoProxy.configure(0)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun invokeVideos(source: AnimeCatalogueSource): List<Video> {
        val method =
            MihonInvoker::class.java.getDeclaredMethod(
                "invokeGetVideoList",
                AnimeCatalogueSource::class.java,
                EpisodeData::class.java,
            )
        method.isAccessible = true
        return method.invoke(
            MihonInvoker,
            source,
            EpisodeData(url = "/ep/1", name = "Episode 1", date_upload = 0L, episode_number = 1f, scanlator = null),
        ) as List<Video>
    }

    private fun invokeDetails(source: Source): JManga {
        val method =
            MihonInvoker::class.java.getDeclaredMethod(
                "invokeGetDetailsManga",
                Source::class.java,
                MangaData::class.java,
            )
        method.isAccessible = true
        return method.invoke(MihonInvoker, source, mangaData()) as JManga
    }

    @Suppress("UNCHECKED_CAST")
    private fun invokeChapters(source: Source): List<JChapter> {
        val method =
            MihonInvoker::class.java.getDeclaredMethod(
                "invokeGetChapterList",
                Source::class.java,
                MangaData::class.java,
            )
        method.isAccessible = true
        return method.invoke(MihonInvoker, source, mangaData()) as List<JChapter>
    }

    private data class UpdateRequest(
        val fetchDetails: Boolean,
        val fetchChapters: Boolean,
    )

    private class NativeSource : Source {
        override val id = 1L
        override val name = "Native 1.6 source"
        val requests = mutableListOf<UpdateRequest>()

        override suspend fun getMangaUpdate(
            manga: SManga,
            chapters: List<SChapter>,
            fetchDetails: Boolean,
            fetchChapters: Boolean,
        ): SMangaUpdate {
            requests += UpdateRequest(fetchDetails, fetchChapters)
            return SMangaUpdate(
                manga = if (fetchDetails) newManga("Updated title") else manga,
                chapters = if (fetchChapters) listOf(newChapter("Chapter 1")) else chapters,
            )
        }

        override suspend fun getMangaDetails(manga: SManga): SManga = error("The bridge must use getMangaUpdate")

        override suspend fun getChapterList(manga: SManga): List<SChapter> = error("The bridge must use getMangaUpdate")
    }

    private class LegacySource : CatalogueSource {
        override val id = 2L
        override val name = "Legacy source"
        override val lang = "en"
        override val supportsLatest = false
        var detailsRequests = 0
        var chapterRequests = 0

        override fun fetchMangaDetails(manga: SManga): Observable<SManga> {
            detailsRequests++
            return Observable.just(newManga("Legacy details"))
        }

        override fun fetchChapterList(manga: SManga): Observable<List<SChapter>> {
            chapterRequests++
            return Observable.just(listOf(newChapter("Legacy chapter")))
        }
    }

    private class LegacyAnimeSource : AnimeHttpSource() {
        override val name = "Legacy Anime"
        override val baseUrl = "https://anime.example.com"
        override val lang = "en"
        override val supportsLatest = false
        override val client: OkHttpClient = OkHttpClient()
        var videoListCalls = 0

        override suspend fun getVideoList(episode: SEpisode): List<Video> {
            videoListCalls++
            return listOf(Video("https://cdn.example.com/legacy.mp4", "1080p", "https://cdn.example.com/legacy.mp4"))
        }
    }

    private class Lib16AnimeSource : AnimeHttpSource() {
        override val name = "Lib16 Anime"
        override val baseUrl = "https://anime.example.com"
        override val lang = "en"
        override val supportsLatest = false
        override val client: OkHttpClient = OkHttpClient()

        override suspend fun getHosterList(episode: SEpisode): List<Hoster> =
            listOf(
                Hoster(hosterUrl = "https://vidmoly.example.com/e/1", hosterName = "Vidmoly"),
                Hoster(hosterUrl = "https://sendvid.example.com/e/1", hosterName = "Sendvid"),
            )

        override suspend fun getVideoList(hoster: Hoster): List<Video> =
            when (hoster.hosterName) {
                "Vidmoly" ->
                    listOf(
                        Video(
                            videoUrl = "https://cdn.example.com/vidmoly.mp4",
                            videoTitle = "720p",
                            initialized = true,
                        ),
                    )
                "Sendvid" ->
                    listOf(
                        Video(
                            videoUrl = "https://sendvid.example.com/unresolved",
                            videoTitle = "1080p",
                            preferred = true,
                            initialized = false,
                        ),
                    )
                else -> emptyList()
            }

        var resolveCalls = 0

        override suspend fun resolveVideo(video: Video): Video =
            video.also { resolveCalls++ }.copy(
                videoUrl = "https://cdn.example.com/sendvid-resolved.m3u8",
                initialized = true,
            )
    }

    private companion object {
        fun newManga(title: String): SManga =
            SManga.create().apply {
                url = "/manga"
                this.title = title
            }

        fun newChapter(name: String): SChapter =
            SChapter.create().apply {
                url = "/chapter"
                this.name = name
            }

        fun mangaData() =
            MangaData(
                url = "/manga",
                title = "Original title",
                artist = null,
                author = null,
                description = null,
                genre = null,
                status = 0,
                thumbnail_url = null,
                initialized = false,
            )
    }
}
