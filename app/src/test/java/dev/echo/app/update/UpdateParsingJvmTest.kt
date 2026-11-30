package dev.echo.app.update

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateParsingJvmTest {
    @Test fun parseReleasesSkipsWindowsOnlyReleaseAndSelectsHighestNewerApk() {
        val windowsOnly = release("0.2.9.1", assetName = "EchoMusic-Windows-x64-0.2.10.msi", versionCode = 0)
        val lowerAndroid = release("0.2.9", assetName = "EchoMusic-20.apk", versionCode = 20)
        val higherAndroid = release("0.3.0", assetName = "EchoMusic-22.apk", versionCode = 22)

        val result = parseReleases(JSONArray().put(windowsOnly).put(lowerAndroid).put(higherAndroid).toString(), installedVersion = 19)

        assertEquals(22L, result!!.versionCode)
        assertEquals("https://github.com/addy1243/Echo/releases/download/v0.3.0/EchoMusic-22.apk", result.url)
    }

    @Test fun parseReleasesIgnoresMalformedReleaseButKeepsValidCandidate() {
        val malformed = release("0.3.0", assetName = "EchoMusic-21.apk", versionCode = 21)
            .apply { getJSONArray("assets").getJSONObject(0).put("digest", JSONObject.NULL) }
        val valid = release("0.2.9", assetName = "EchoMusic-20.apk", versionCode = 20)

        assertEquals(20L, parseReleases(JSONArray().put(malformed).put(valid).toString(), installedVersion = 19)!!.versionCode)
    }

    @Test fun parseReleasesRejectsInstalledAndOlderVersions() {
        val installed = release("0.2.9", assetName = "EchoMusic-20.apk", versionCode = 20)
        val older = release("0.2.8", assetName = "EchoMusic-19.apk", versionCode = 19)

        assertNull(parseReleases(JSONArray().put(installed).put(older).toString(), installedVersion = 20))
    }

    private fun release(versionName: String, assetName: String, versionCode: Long = assetName.substringAfter("EchoMusic-").substringBefore('.').toLong()) =
        JSONObject().put("tag_name", "v$versionName").put("name", "Echo $versionName")
            .put("body", "Fixes").put("draft", false).put("prerelease", false)
            .put("assets", JSONArray().put(JSONObject().put("name", assetName).put("state", "uploaded")
                .put("size", 123).put("digest", "sha256:" + "a".repeat(64))
                .put("browser_download_url", "https://github.com/addy1243/Echo/releases/download/v$versionName/EchoMusic-$versionCode.apk")))
}
