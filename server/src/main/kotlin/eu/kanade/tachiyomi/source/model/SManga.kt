@file:Suppress("ktlint:standard:property-naming")

package eu.kanade.tachiyomi.source.model

import kotlinx.serialization.json.JsonObject
import java.io.Serializable

interface SManga : Serializable {
    var url: String

    var title: String

    var artist: String?

    var author: String?

    var description: String?

    var genre: String?

    // TachiyomiX 1.7. The nested enum names are part of the extension ABI.
    var genres: List<String>
    var banner: String?
    var contentRating: ContentRating?
    var readingMode: ReadingMode?
    var trackers: Map<Tracker, String>

    // Keiyoushi's shared DTO mapper references these JVM types even when
    // the source returns no links, ratings or statistics.
    var altTitles: List<String>
    var language: String?
    var originalLanguage: String?
    var rating: Rating?
    var externalLinks: List<ExternalLink>
    var extraInfo: List<ExtraInfo>
    var stats: Stats

    data class Rating(
        val score: Int,
        val votes: Int?,
    ) : Serializable

    data class ExternalLink(
        val label: String?,
        val url: String,
        val language: String?,
    ) : Serializable

    data class ExtraInfo(
        val label: String?,
        val value: String,
    ) : Serializable

    data class Stats(
        val views: Long? = null,
        val likes: Long? = null,
        val followers: Long? = null,
    ) : Serializable

    enum class ContentRating {
        Everyone,
        Teen,
        Mature,
        Adults,
    }

    enum class ReadingMode {
        RightToLeft,
        LeftToRight,
        LongStrip,
    }

    enum class Tracker {
        AniList,
        Bangumi,
        Comick,
        Hikka,
        Kitsu,
        MangaBaka,
        MangaUpdates,
        MyAnimeList,
        Shikimori,
        AnimePlanet,
        NovelUpdates,
    }

    var status: Int

    var thumbnail_url: String?

    var update_strategy: UpdateStrategy

    /**
     * Source-specific metadata introduced by TachiyomiX 1.6.
     */
    var memo: JsonObject

    var initialized: Boolean

    fun copyFrom(other: SManga) {
        if (other.author != null) {
            author = other.author
        }

        if (other.artist != null) {
            artist = other.artist
        }

        if (other.description != null) {
            description = other.description
        }

        if (other.genre != null) {
            genre = other.genre
        }

        if (other.thumbnail_url != null) {
            thumbnail_url = other.thumbnail_url
        }

        // Older APKs can supply their own SManga without the 1.7 accessors.
        try {
            if (other.genres.isNotEmpty()) genres = other.genres
            other.banner?.let { banner = it }
            other.contentRating?.let { contentRating = it }
            other.readingMode?.let { readingMode = it }
            if (other.trackers.isNotEmpty()) trackers = other.trackers
            if (other.altTitles.isNotEmpty()) altTitles = other.altTitles
            other.language?.let { language = it }
            other.originalLanguage?.let { originalLanguage = it }
            other.rating?.let { rating = it }
            if (other.externalLinks.isNotEmpty()) externalLinks = other.externalLinks
            if (other.extraInfo.isNotEmpty()) extraInfo = other.extraInfo
            stats = other.stats
        } catch (_: AbstractMethodError) {
            // Legacy implementation.
        }
        status = other.status
        runCatching { other.memo }.getOrNull()?.let { memo = it }

        if (!initialized) {
            initialized = other.initialized
        }
    }

    companion object {
        const val UNKNOWN = 0
        const val ONGOING = 1
        const val COMPLETED = 2
        const val LICENSED = 3
        const val PUBLISHING_FINISHED = 4
        const val CANCELLED = 5
        const val ON_HIATUS = 6

        fun create(): SManga = SMangaImpl()
    }
}
