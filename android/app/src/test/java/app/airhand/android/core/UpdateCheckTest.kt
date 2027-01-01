package app.airhand.android.core

import app.airhand.android.data.Settings
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 自动更新选版本的规则（和桌面版 client/src-tauri/src/update/mod.rs 的测试是同一套） */
class UpdateCheckTest {
    private val repo = "sqlpxc/airhand"

    private fun v(s: String) = AppVersion.parse(s)!!

    @Test
    fun retriesAreBoundedAndRestartAfterACompletedCheck() {
        val schedule = UpdateSchedule()
        assertEquals(0L, schedule.due)
        assertEquals(60_000L, schedule.completed(5_000L, true))
        assertEquals(65_000L, schedule.due)
        assertEquals(300_000L, schedule.completed(66_000L, true))
        assertEquals(366_000L, schedule.due)
        assertNull(schedule.completed(370_000L, true))
        assertEquals(370_000L + 6 * 3_600_000L, schedule.due)
        assertEquals(60_000L, schedule.completed(schedule.due, true))
        assertNull(schedule.completed(schedule.due, false))
        assertEquals(60_000L, schedule.completed(schedule.due, true))
        schedule.reset()
        assertEquals(0L, schedule.due)
        assertEquals(60_000L, schedule.completed(42_000L, true))
    }

    @Test
    fun onlyTemporaryConnectionErrorsTriggerShortRetries() {
        assertTrue(transientUpdateError(java.net.SocketTimeoutException()))
        assertTrue(transientUpdateError(java.net.UnknownHostException()))
        assertTrue(transientUpdateError(UpdateHttpError(503)))
        assertFalse(transientUpdateError(UpdateHttpError(403)))
        assertFalse(transientUpdateError(UpdateHttpError(429)))
        assertFalse(transientUpdateError(InvalidManifest()))
        assertFalse(transientUpdateError(java.io.IOException("invalid redirect")))
    }

    private fun release(tag: String, prerelease: Boolean, withApk: Boolean = true, draft: Boolean = false): JSONObject {
        val ver = tag.removePrefix("v")
        val assets = JSONArray().put(
            JSONObject()
                .put("name", "SHA256SUMS.txt")
                .put("browser_download_url", "https://github.com/$repo/releases/download/$tag/SHA256SUMS.txt"),
        )
        if (withApk) {
            assets.put(
                JSONObject()
                    .put("name", "Airhand_${ver}_android.apk")
                    .put("browser_download_url", "https://github.com/$repo/releases/download/$tag/Airhand_${ver}_android.apk")
                    .put("size", 17_000_000)
                    .put("digest", "sha256:" + "AB".repeat(32)),
            )
        }
        return JSONObject()
            .put("tag_name", tag)
            .put("draft", draft)
            .put("prerelease", prerelease)
            .put("html_url", "https://github.com/$repo/releases/tag/$tag")
            .put("assets", assets)
    }

    private fun list() = JSONArray()
        .put(release("v0.4.1-rc.4", true))
        .put(release("v0.4.1-rc.10", true))
        .put(release("v0.4.0", false))
        .put(release("v0.4.0-rc.5", true))
        .put(release("v0.3.1", false))

    private fun picked(l: JSONArray, c: UpdateChannel, current: String) = UpdateCheck.pick(l, c, v(current), repo)?.version

    @Test
    fun versions() {
        assertTrue(v("0.4.1") > v("0.4.1-rc.10"))
        assertTrue(v("0.4.1-rc.10") > v("0.4.1-rc.9"))
        assertTrue(v("0.4.1-rc.1") > v("0.4.0"))
        assertTrue(v("0.10.0") > v("0.9.9"))
        assertTrue(v("1.0.0-alpha") < v("1.0.0-alpha.1"))
        assertTrue(v("1.0.0-alpha.1") < v("1.0.0-beta"))
        assertTrue(v("1.0.0-2") < v("1.0.0-rc"))
        assertEquals(0, v("v0.4.0").compareTo(v("0.4.0")))
        assertEquals("0.4.1-rc.4", v("0.4.1-rc.4").toString())
        assertTrue(v("0.4.1-rc.4").prerelease)
        assertFalse(v("0.4.1").prerelease)
        assertNull(AppVersion.parse("nightly"))
        assertNull(AppVersion.parse("0.4"))
    }

    @Test
    fun stableChannelOnlyTakesReleases() {
        assertEquals("0.4.0", picked(list(), UpdateChannel.STABLE, "0.3.1"))
        assertNull(picked(list(), UpdateChannel.STABLE, "0.4.0"))
        // 装着预发布版、换回了正式版：不降级
        assertNull(picked(list(), UpdateChannel.STABLE, "0.4.1-rc.4"))
    }

    @Test
    fun prereleaseChannelTakesTheNewest() {
        assertEquals("0.4.1-rc.10", picked(list(), UpdateChannel.PRERELEASE, "0.4.0"))
        assertNull(picked(list(), UpdateChannel.PRERELEASE, "0.4.1-rc.10"))
        assertEquals("0.4.1", picked(list().put(release("v0.4.1", false)), UpdateChannel.PRERELEASE, "0.4.1-rc.10"))
    }

    @Test
    fun skipsDraftsOddTagsAndReleasesWithoutTheApk() {
        val l = JSONArray()
            .put(release("v0.5.0", false, draft = true))
            // 版本号带 -rc 却没标成 Pre-release 的也算预发布
            .put(release("v0.4.2-rc.1", false))
            .put(release("nightly", false))
            .put(release("v0.4.3", false, withApk = false))
            .put(release("v0.4.1", false))
        assertEquals("0.4.1", picked(l, UpdateChannel.STABLE, "0.4.0"))
    }

    @Test
    fun apkMustComeFromTheRepo() {
        val r = release("v0.4.1", false)
        r.getJSONArray("assets").getJSONObject(1).put("browser_download_url", "https://example.com/Airhand.apk")
        assertNull(picked(JSONArray().put(r), UpdateChannel.STABLE, "0.4.0"))
    }

    @Test
    fun pickedReleaseDetails() {
        val r = UpdateCheck.pick(JSONArray().put(release("v0.4.1", false)), UpdateChannel.STABLE, v("0.4.0"), repo)!!
        assertFalse(r.prerelease)
        assertEquals("https://github.com/$repo/releases/tag/v0.4.1", r.page)
        assertEquals("Airhand_0.4.1_android.apk", r.assetName)
        assertEquals(17_000_000L, r.size)
        assertEquals("ab".repeat(32), r.sha256)
        assertTrue(r.sums!!.endsWith("/v0.4.1/SHA256SUMS.txt"))
    }

    @Test
    fun checksums() {
        assertEquals("ab".repeat(32), UpdateCheck.digest("sha256:" + "AB".repeat(32)))
        assertNull(UpdateCheck.digest("md5:abc"))
        assertNull(UpdateCheck.digest(null))
        val sums = "${"11".repeat(32)}  Airhand_0.4.1_windows-x64-setup.exe\n${"CD".repeat(32)}  Airhand_0.4.1_android.apk\n"
        assertEquals("cd".repeat(32), UpdateCheck.sumOf(sums, "Airhand_0.4.1_android.apk"))
        assertNull(UpdateCheck.sumOf(sums, "Airhand_0.4.1_ios-unsigned.ipa"))
    }

    @Test
    fun repoNames() {
        assertTrue(UpdateCheck.validRepo("sqlpxc/airhand"))
        for (bad in listOf("", "airhand", "/airhand", "sqlpxc/", "a/b/c", "a b/c")) assertFalse(bad, UpdateCheck.validRepo(bad))
    }

    @Test
    fun proxyPrefixes() {
        assertEquals("", UpdateProxy.normalize(""))
        assertEquals(UpdateProxy.GH_PROXY, UpdateProxy.normalize(" https://gh-proxy.org/// "))
        assertEquals(UpdateProxy.GH_PROXY_COM, UpdateProxy.normalize(" https://gh-proxy.com/// "))
        assertEquals("https://mirror.example:8443/gh/", UpdateProxy.normalize("https://mirror.example:8443/gh"))
        for (bad in listOf(
            "http://mirror.org", "file:///tmp", "https:///github.com", "https://a@b.org",
            "https://a:b@b.org", "https://b.org?q", "https://a.org/#", "https://a.org/%2e",
            "https://b.org/../a", "https://b.org:0", "https://b.org:65536", "https://a.org\\b",
            "https://a.org/\nb", "https://a.org/" + "x".repeat(512),
        )) assertNull(bad, UpdateProxy.normalize(bad))
    }

    // Node 发布脚本签出的样例，与桌面端共用。key 只供测试，生产构建不会从响应里取公钥。
    private val fixture by lazy {
        JSONObject(File(System.getProperty("airhand.repo"), ".github/scripts/test-update.json").readText())
    }

    @Test
    fun prefersMotideAndVerifiesTheSelectedName() {
        val current = JSONObject(File(System.getProperty("airhand.repo"), ".github/scripts/test-update-motide.json").readText())
        val release = release("v1.2.3", false)
        val assets = release.getJSONArray("assets")
        val name = "Motide_1.2.3_android.apk"
        val url = "https://github.com/$repo/releases/download/v1.2.3/$name"
        assets.put(JSONObject().put("name", name).put("browser_download_url", url))
        val candidate = UpdateCheck.pick(JSONArray().put(release), UpdateChannel.STABLE, v("1.2.2"), repo)!!
        assertEquals(name, candidate.assetName)
        val verified = UpdateManifest.verify(current.toString(), current.getString("key"), repo, candidate)
        assertEquals(url, verified.url)
        assertEquals(3L, verified.size)
        assertThrows(InvalidManifest::class.java) {
            UpdateManifest.verify(fixture.toString(), fixture.getString("key"), repo, candidate)
        }
        assets.remove(1)
        assertEquals(url, UpdateCheck.pick(JSONArray().put(release), UpdateChannel.STABLE, v("1.2.2"), repo)?.url)
    }

    @Test
    fun signedChecksUseProxyAndOnlyTrustSignedInstallerMetadata() {
        val proxy = UpdateProxy.GH_PROXY_COM
        val key = fixture.getString("key")
        for (channel in UpdateChannel.entries) {
            val calls = mutableListOf<String>()
            val r = UpdateCheck.check(repo, channel, v("1.2.2"), proxy, key) { url, api ->
                calls.add(url)
                val hint = release("v1.2.3", false).put("html_url", "https://github.com/$repo/releases/tag/other")
                if (!api) fixture.toString()
                else if (channel == UpdateChannel.STABLE) hint.toString() else list().put(hint).toString()
            }!!
            val query = if (channel == UpdateChannel.STABLE) "/latest" else "?per_page=30"
            val base = "https://github.com/$repo/releases"
            assertEquals(listOf("https://api.github.com/repos/$repo/releases$query", "$base/download/v1.2.3/Airhand-update.json"), calls)
            assertEquals("$base/tag/v1.2.3", r.page)
            assertEquals("$proxy$base/download/v1.2.3/Airhand_1.2.3_android.apk", r.url)
            assertEquals(3L, r.size)
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", r.sha256)
            assertNull(r.sums)
        }
    }

    @Test
    fun noUnsignedFallbackOrReplay() {
        val key = fixture.getString("key")
        val proxy = UpdateProxy.GH_PROXY
        val text = fixture.toString()
        val candidate = UpdateCheck.pick(JSONArray().put(release("v1.2.3", false)), UpdateChannel.STABLE, v("1.2.2"), repo)!!
        fun reject(body: String = text, source: String = repo, r: UpdateRelease = candidate) {
            assertThrows(InvalidManifest::class.java) { UpdateManifest.verify(body, key, source, r) }
        }
        reject("{}")
        reject(text.replace("ba7816bf", "ff7816bf"))
        reject(source = "other/airhand")
        reject(r = candidate.copy(version = "1.2.4"))
        reject(r = candidate.copy(prerelease = true))
        assertThrows(InvalidManifest::class.java) {
            UpdateCheck.check(repo, UpdateChannel.STABLE, v("1.2.2"), "https://token@gh-proxy.com/", "") { _, _ -> error("invalid source must not be requested") }
        }
        for (prefix in listOf(proxy, "")) {
            assertThrows(InvalidManifest::class.java) {
                UpdateCheck.check(repo, UpdateChannel.STABLE, v("1.2.2"), prefix, key) { _, api ->
                    if (api) release("v1.2.3", false).toString() else "{}"
                }
            }
        }
    }

    @Test
    fun unsignedAcceleratesOnlyCanonicalAssetWithDirectDigestAndSize() {
        val proxy = UpdateProxy.GH_PROXY_COM
        val canonical = "https://github.com/$repo/releases/download/v1.2.3/Airhand_1.2.3_android.apk"
        val sums = "https://github.com/$repo/releases/download/v1.2.3/SHA256SUMS.txt"
        for ((digest, size) in listOf(("sha256:" + "AB".repeat(32)) to 5, null to 5, ("sha256:" + "AB".repeat(32)) to 0)) {
            val hint = release("v1.2.3", false)
            val apk = hint.getJSONArray("assets").getJSONObject(1).put("size", size)
            if (digest == null) apk.remove("digest") else apk.put("digest", digest)
            val r = UpdateCheck.check(repo, UpdateChannel.STABLE, v("1.2.2"), proxy, "") { url, api ->
                assertTrue(api)
                assertEquals("https://api.github.com/repos/$repo/releases/latest", url)
                hint.toString()
            }!!
            if (digest != null && size > 0) {
                assertEquals(proxy + canonical, r.url)
                assertEquals("ab".repeat(32), r.sha256)
                assertNull(r.sums)
            } else {
                assertEquals(canonical, r.url)
                assertEquals(sums, r.sums)
            }
        }
        for (bad in listOf("$canonical?token=secret", "$canonical#token", canonical.replace("v1.2.3/", "v1.2.4/"), "https://github.com/other/airhand/releases/download/v1.2.3/other.apk")) {
            val hint = release("v1.2.3", false)
            hint.getJSONArray("assets").getJSONObject(1).put("browser_download_url", bad)
            assertNull(UpdateCheck.check(repo, UpdateChannel.STABLE, v("1.2.2"), proxy, "") { _, _ -> hint.toString() })
        }
    }

    /** 更新的设置：默认正式版、自动检查，记得住；认不出来的通道当作正式版 */
    @Test
    fun settings() {
        val def = Settings.parse(JSONObject())
        assertEquals(UpdateChannel.STABLE, def.updateChannel)
        assertTrue(def.checkUpdates)
        assertEquals("", def.updateProxy)
        assertEquals("", Settings.parse(JSONObject().put("updateProxy", "http://example.org")).updateProxy)
        val custom = Settings(updateChannel = UpdateChannel.PRERELEASE, updateProxy = UpdateProxy.GH_PROXY, checkUpdates = false)
        assertEquals(custom, Settings.parse(custom.toJson()))
        val com = custom.copy(updateProxy = UpdateProxy.GH_PROXY_COM)
        assertEquals(com, Settings.parse(com.toJson()))
        assertEquals(UpdateChannel.STABLE, Settings.parse(JSONObject().put("updateChannel", "beta")).updateChannel)
    }
}
