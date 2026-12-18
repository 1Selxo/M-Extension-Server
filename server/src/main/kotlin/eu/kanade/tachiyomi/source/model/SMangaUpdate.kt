package eu.kanade.tachiyomi.source.model

import kotlinx.coroutines.runBlocking

/** TachiyomiX 1.7 lets each part of an update be fetched independently. */
class SMangaUpdate(
    val manga: suspend () -> SManga,
    val chapters: suspend () -> List<SChapter>,
    val related: (suspend () -> List<SManga>)? = null,
) {
    constructor(manga: SManga, chapters: List<SChapter>) : this({ manga }, { chapters })

    // 1.6 callers link the eager getters by their JVM return types.
    @JvmName("getManga")
    fun legacyManga(): SManga = runBlocking { manga() }

    @JvmName("getChapters")
    fun legacyChapters(): List<SChapter> = runBlocking { chapters() }
}
