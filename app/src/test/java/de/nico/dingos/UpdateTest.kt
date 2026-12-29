package de.nico.dingos

import org.junit.Assert.*
import org.junit.Test
import java.net.URL

class UpdateTest {
    private val sha = "a".repeat(64)
    private fun answer(tag: String = "v1.17", name: String = "dingos-1.17.apk", digest: String = "\"sha256:$sha\"", size: Int = 400_000,
        url: String = "https://github.com/nicoflbr/DingOS/releases/download/v1.17/dingos-1.17.apk", more: String = "") =
        """{"tag_name":"$tag"$more,"assets":[{"name":"$name.sha256","size":80},{"name":"$name","digest":$digest,"size":$size,"browser_download_url":"$url"}]}"""
    private fun refused(json: String) { assertThrows(UpdateError::class.java) { Update.parse(json, "1.16") } }

    @Test fun onlyStrictlyNewerVersions() {
        assertTrue(Update.newer("1.17", "1.16")); assertTrue(Update.newer("1.10", "1.9")); assertTrue(Update.newer("2.0", "1.99")); assertTrue(Update.newer("1.16.1", "1.16"))
        assertFalse(Update.newer("1.16", "1.16")); assertFalse(Update.newer("1.16.0", "1.16")); assertFalse(Update.newer("1.9", "1.10"))
        for (v in listOf("", "2", "2.0-beta", "v2.0", "99999999999.0", "part")) assertFalse(v, Update.newer(v, "1.16"))
    }

    @Test fun onlyGitHubOverHttps() {
        for (u in listOf("https://github.com/x", "https://api.github.com/x", "https://release-assets.githubusercontent.com/x")) assertTrue(u, Update.allowed(URL(u)))
        for (u in listOf("http://github.com/x", "https://github.com.example.org/x", "https://evilgithubusercontent.com/x", "https://gist.github.com/x", "https://github.com:8443/x", "https://github.com@example.org/x", "https://a@github.com/x"))
            assertFalse(u, Update.allowed(URL(u)))
    }

    @Test fun readsTheRelease() {
        assertEquals(Release("1.17", "https://github.com/nicoflbr/DingOS/releases/download/v1.17/dingos-1.17.apk", sha, 400_000), Update.parse(answer(), "1.16"))
        assertNull(Update.parse(answer(), "1.17")); assertNull(Update.parse(answer(), "1.18"))
        assertNull(Update.parse(answer(more = ",\"prerelease\":true"), "1.16"))
    }

    @Test fun refusesAnythingUnclear() {
        refused("no json"); refused("{}"); refused(answer(tag = "latest")); refused(answer(name = "other.apk"))
        refused(answer(digest = "null")); refused(answer(digest = "\"sha256:123\"")); refused(answer(digest = "\"md5:$sha\""))
        refused(answer(size = 0)); refused(answer(size = 900_000_000)); refused(answer(url = "https://example.org/dingos-1.17.apk"))
    }

    @Test fun checksum() = assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Update.sha("abc".toByteArray()))
}
