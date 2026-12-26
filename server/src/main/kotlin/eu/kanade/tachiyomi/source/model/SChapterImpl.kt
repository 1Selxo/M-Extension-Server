@file:Suppress("ktlint:standard:property-naming")

package eu.kanade.tachiyomi.source.model

import kotlinx.serialization.json.JsonObject

class SChapterImpl : SChapter {
    override lateinit var url: String

    override lateinit var name: String

    override var date_upload: Long = 0

    override var chapter_number: Float = -1f

    override var scanlator: String? = null
    override var scanlators: List<String> = emptyList()
    override var thumbnail: SChapter.Thumbnail? = null
    override var hasMusic: Boolean = false
    override var number: String? = null
    override var volume: String? = null
    override var language: String? = null
    override var note: String? = null
    override var contentAccess: SChapter.ContentAccess = SChapter.ContentAccess.Open
    override var stats: SChapter.Stats = SChapter.Stats()

    override var memo: JsonObject = JsonObject(emptyMap())
}
