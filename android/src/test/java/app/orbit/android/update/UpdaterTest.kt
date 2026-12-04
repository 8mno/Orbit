package app.orbit.android.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdaterTest {
    private fun release(tag: String, assetName: String, url: String) =
        """{"tag_name":"$tag","assets":[{"name":"other.txt","browser_download_url":"https://x/o","size":1},
           {"name":"$assetName","browser_download_url":"$url","size":42}]}"""

    @Test
    fun readsBuildNumberAndApkUrl() {
        val info = parseLatestRelease(release("v0.1.7", "orbit-android.apk", "https://github.com/a/orbit-android.apk"))!!
        assertEquals(1_007L, info.build)
        assertEquals("0.1.7", info.version)
        assertEquals("https://github.com/a/orbit-android.apk", info.apkUrl)
        assertEquals(42L, info.sizeBytes)
    }

    @Test
    fun ignoresReleasesWithoutApkOrBuildTag() {
        assertNull(parseLatestRelease(release("v0.1.7", "something.apk", "https://x/y")))
        assertNull(parseLatestRelease(release("build-12", "orbit-android.apk", "https://x/y")))
        assertNull(parseLatestRelease(release("v0.1.3", "orbit-android.apk", "http://insecure/y")))
    }
}
