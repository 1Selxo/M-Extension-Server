@file:Suppress("ktlint:standard:property-naming")

package eu.kanade.tachiyomi.source.model

import kotlinx.serialization.json.JsonObject
import java.io.Serializable

interface SChapter : Serializable {
    var url: String

    var name: String

    var date_upload: Long

    var chapter_number: Float

    var scanlator: String?
    var scanlators: List<String>
    var thumbnail: Thumbnail?
    var hasMusic: Boolean

    class Thumbnail(
        val url: String,
        val aspectRatio: Double = 1.0,
    )

    /**
     * Source-specific metadata introduced by TachiyomiX 1.6.
     */
    var memo: JsonObject

    fun copyFrom(other: SChapter) {
        name = other.name
        url = other.url
        date_upload = other.date_upload
        chapter_number = other.chapter_number
        scanlator = other.scanlator
        try {
            scanlators = other.scanlators
            thumbnail = other.thumbnail
            hasMusic = other.hasMusic
        } catch (_: AbstractMethodError) {
            // Legacy implementation.
        }
        runCatching { other.memo }.getOrNull()?.let { memo = it }
    }

    companion object {
        fun create(): SChapter = SChapterImpl()
    }
}
