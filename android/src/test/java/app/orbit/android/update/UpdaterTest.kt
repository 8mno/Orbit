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

    @Test
    fun readsNotesAndChecksumAsset() {
        val json = """{"tag_name":"v0.1.9","body":"## What's new\n- Faster","assets":[
            {"name":"SHA256SUMS","browser_download_url":"https://x/sums","size":9},
            {"name":"orbit-android.apk","browser_download_url":"https://x/apk","size":42}]}"""
        val info = parseLatestRelease(json)!!
        assertEquals("https://x/sums", info.sumsUrl)
        assertEquals(true, info.notes.contains("Faster"))
    }

    @Test
    fun findsTheDigestForAFile() {
        val digest = "a".repeat(64)
        val sums = "$digest  orbit-android.apk\n${"b".repeat(64)}  orbit-desktop.deb\n"
        assertEquals(digest, checksumFor(sums, "orbit-android.apk"))
        assertNull(checksumFor(sums, "missing.apk"))
        assertNull(checksumFor("nothex  orbit-android.apk", "orbit-android.apk"))
    }
}
