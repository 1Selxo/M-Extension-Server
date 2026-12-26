package mextensionserver.util

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class PackageToolsTest {
    @Test
    fun `reads package information and extension metadata from the same APK`() {
        val apk = File("src/perf/resources/perf-extension.apk")
        val info = PackageTools.getPackageInfo(apk.absolutePath)

        assertEquals("eu.kanade.tachiyomi.extension.all.perffixture", info.packageName)
        assertEquals("1.4.1", info.versionName)
        assertEquals(PackageTools.EXTENSION_FEATURE, info.reqFeatures.single().name)
        assertEquals(".PerfFixture", info.applicationInfo.metaData.getString(PackageTools.METADATA_SOURCE_CLASS))
        assertEquals("0", info.applicationInfo.metaData.getString(PackageTools.METADATA_NSFW))
    }
}
