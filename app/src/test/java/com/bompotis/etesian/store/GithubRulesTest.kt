package com.bompotis.etesian.store

import com.bompotis.etesian.store.data.github.Asset
import com.bompotis.etesian.store.data.github.Etesian
import com.bompotis.etesian.store.data.github.GithubRules
import com.bompotis.etesian.store.data.github.Release
import com.bompotis.etesian.store.install.AutoUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubRulesTest {
    private val arm = listOf("arm64-v8a", "armeabi-v7a", "armeabi")
    private fun asset(name: String, id: Long = name.hashCode().toLong()) = Asset(id, name, 10, "https://github.com/o/r/releases/download/t/$name")
    private fun release(tag: String, at: Long, vararg names: String, pre: Boolean = false, draft: Boolean = false) =
        Release(at, tag, tag, "", pre, draft, at, names.map { asset(it) })

    @Test fun repoFromWhatWasTyped() {
        assertEquals("Etesian-design/glance", GithubRules.repo("Etesian-design/glance"))
        assertEquals("Etesian-design/glance", GithubRules.repo(" https://github.com/Etesian-design/glance/ "))
        assertEquals("o/r", GithubRules.repo("github.com/o/r.git"))
        assertEquals("o/r", GithubRules.repo("https://www.github.com/o/r/releases/tag/v1"))
        assertNull(GithubRules.repo("glance"))
        assertNull(GithubRules.repo("https://gitlab.com/o/r"))
        assertNull(GithubRules.repo("example.org/fdroid/repo"))
        assertNull(GithubRules.repo("o/r r"))
        assertNull(GithubRules.repo("o/.."))
    }

    @Test fun parsesGithubsAnswer() {
        val l = GithubRules.parse(
            """[{"id":7,"tag_name":"v1.2.0","name":null,"body":"Notes","prerelease":false,"draft":false,
               "published_at":"2026-12-01T10:00:00Z","assets":[{"id":70,"name":"a.apk","size":123,
               "browser_download_url":"https://github.com/o/r/releases/download/v1.2.0/a.apk"}]}]""",
        )
        assertEquals(1, l.size)
        assertEquals("v1.2.0", l[0].tag)
        assertEquals("", l[0].name)
        assertEquals("Notes", l[0].notes)
        assertEquals(1796119200000, l[0].published)
        assertEquals(123, l[0].assets[0].size)
    }

    @Test fun takesTheNewestReleaseThatHasAnApk() {
        val p = GithubRules.pick(
            listOf(release("v1", 1, "app.apk"), release("v3", 3, "source.zip"), release("v2", 2, "app.apk", "app.apk.sha256")),
            prereleases = false, abis = arm,
        )!!
        assertEquals("v2", p.release.tag)
        assertEquals("app.apk", p.apk.name)
        assertEquals("app.apk.sha256", p.sha256!!.name)
    }

    @Test fun preReleasesAndDraftsOnlyWhenAsked() {
        val l = listOf(release("v1", 1, "a.apk"), release("v2-beta", 2, "a.apk", pre = true), release("v3", 3, "a.apk", draft = true))
        assertEquals("v1", GithubRules.pick(l, false, arm)!!.release.tag)
        assertEquals("v2-beta", GithubRules.pick(l, true, arm)!!.release.tag)
    }

    @Test fun takesTheApkForThisPhone() {
        fun apk(vararg names: String, abis: List<String> = arm) = GithubRules.pick(listOf(release("v1", 1, *names)), false, abis)?.apk?.name
        assertEquals("app-arm64-v8a-release.apk", apk("app-x86_64-release.apk", "app-universal-release.apk", "app-arm64-v8a-release.apk", "app-armeabi-v7a-release.apk"))
        assertEquals("app-universal.apk", apk("app-x86.apk", "app-universal.apk"))
        assertEquals("app.apk", apk("app-x86_64.apk", "app.apk", "notes.txt", "app.apk.sha256"))
        // a 32-bit build is taken before none at all, never one for another processor
        assertEquals("app-armeabi-v7a.apk", apk("app-x86.apk", "app-armeabi-v7a.apk"))
        assertNull(apk("app-x86.apk", "app-x86_64.apk"))
        assertEquals("app-x86_64.apk", apk("app-x86.apk", "app-x86_64.apk", "app-arm64-v8a.apk", abis = listOf("x86_64", "x86")))
        assertEquals("app-aarch64.apk", apk("app-amd64.apk", "app-aarch64.apk"))
        // a debug build only when there is nothing else
        assertEquals("app-release.apk", apk("app-debug.apk", "app-release.apk"))
        assertEquals("app-debug.apk", apk("app-debug.apk"))
    }

    @Test fun aTagIsTheInstalledVersion() {
        assertTrue(GithubRules.sameVersion("v0.8.2", "0.8.2"))
        assertTrue(GithubRules.sameVersion("1.2", "1.2.0"))
        assertTrue(GithubRules.sameVersion("release-3.1.4", "3.1.4"))
        assertFalse(GithubRules.sameVersion("v0.8.3", "0.8.2"))
        assertFalse(GithubRules.sameVersion("v1.0.0-beta1", "1.0.0"))
        assertFalse(GithubRules.sameVersion("nightly", "1.0.0"))
        assertFalse(GithubRules.sameVersion("v1", null))
        assertEquals(listOf(1, 2, 3), GithubRules.numbers("v1.2.3-rc1"))
        assertNull(GithubRules.numbers("nightly"))
    }

    @Test fun readsAnApkOnlyWhenItMustBeKnown() {
        // already read
        assertFalse(GithubRules.mustRead(5, 5, true, true, "1.0", "v2.0"))
        // a repository just added: its app isn't known
        assertTrue(GithubRules.mustRead(5, null, false, false, null, "v2.0"))
        // not on the phone: read when it is installed
        assertFalse(GithubRules.mustRead(5, null, true, false, null, "v2.0"))
        // the release is what is installed
        assertFalse(GithubRules.mustRead(5, 4, true, true, "2.0", "v2.0"))
        // it may be an update
        assertTrue(GithubRules.mustRead(5, 4, true, true, "1.9", "v2.0"))
    }

    @Test fun publishedSha256() {
        val h = "a".repeat(64)
        assertEquals(h, GithubRules.sha256("$h  app.apk\n", "app.apk"))
        assertEquals(h, GithubRules.sha256(h.uppercase(), "app.apk"))
        assertEquals(h, GithubRules.sha256("${"b".repeat(64)}  other.apk\n$h  app.apk\n", "app.apk"))
        assertNull(GithubRules.sha256("${"b".repeat(64)}  x.apk\n${"c".repeat(64)}  y.apk\n", "app.apk"))
        assertNull(GithubRules.sha256("not a hash", "app.apk"))
    }

    @Test fun firstKeyIsKeptAndAnotherRefused() {
        val first = GithubRules.signer(emptySet(), "AA", emptyList())
        assertTrue(first.accepted)
        assertEquals(setOf("aa"), first.pins)
        assertTrue(GithubRules.signer(first.pins, "aa", emptyList()).accepted)
        val other = GithubRules.signer(first.pins, "bb", emptyList())
        assertFalse(other.accepted)
        assertEquals(setOf("aa"), other.pins)
        assertFalse(GithubRules.signer(first.pins, "", emptyList()).accepted)
    }

    @Test fun aRotatedKeyIsAcceptedWithItsProof() {
        // signed with bb, proving it replaced aa (Android's key rotation): accepted, and bb is kept too
        val rotated = GithubRules.signer(setOf("aa"), "bb", listOf("aa"))
        assertTrue(rotated.accepted)
        assertEquals(setOf("aa", "bb"), rotated.pins)
        // proving a link to a key that was never accepted is nothing
        assertFalse(GithubRules.signer(setOf("aa"), "bb", listOf("cc")).accepted)
    }

    @Test fun etesianAppsArePinnedToTheAppKey() {
        val glance = Etesian.app("etesian-design/GLANCE")!!
        val store = Etesian.app("Etesian-design/store")!!
        val old = "202f323494f14538531f1675ece38c900a9d8e7902bca381c20f7847d8bf7804"
        val key = "e".repeat(64)
        // a build that carries the app key
        assertTrue(GithubRules.signer(Etesian.pins(store, key), key, emptyList()).accepted)
        assertFalse(GithubRules.signer(Etesian.pins(store, key), "f".repeat(64), emptyList()).accepted)
        // Glance: its releases up to 0.8.2 (the old key), and later ones, the app key with the rotation's proof
        assertTrue(GithubRules.signer(Etesian.pins(glance, key), old, emptyList()).accepted)
        assertTrue(GithubRules.signer(Etesian.pins(glance, key), key, listOf(old)).accepted)
        // a build without the app key: Glance is still held to its old key or a proven rotation from it
        assertTrue(GithubRules.signer(Etesian.pins(glance, ""), key, listOf(old)).accepted)
        assertFalse(GithubRules.signer(Etesian.pins(glance, ""), key, emptyList()).accepted)
        // and the Store trusts the first key it sees
        assertTrue(GithubRules.signer(Etesian.pins(store, ""), key, emptyList()).accepted)
        assertNull(Etesian.app("someone/else"))
    }

    @Test fun anAppWithAKeyOfItsOwnIsHeldToThatOneAlone() {
        val cloud = Etesian.app("Phorepoc/cloud-companion")!!
        val etesian = "e".repeat(64)
        for (built in listOf(etesian, "")) {
            assertTrue(GithubRules.signer(Etesian.pins(cloud, built), cloud.ownKey!!, emptyList()).accepted)
            assertFalse(GithubRules.signer(Etesian.pins(cloud, built), etesian, emptyList()).accepted)
        }
    }

    @Test fun everyAppOfOursIsListedOnceAndWhole() {
        assertEquals(Etesian.APPS.size, Etesian.APPS.map { it.repo.lowercase() }.toSet().size)
        assertEquals(Etesian.APPS.size, Etesian.APPS.map { it.packageName }.toSet().size)
        for (a in Etesian.APPS) {
            assertTrue(a.repo, Regex("[\\w.-]+/[\\w.-]+").matches(a.repo) && a.name.isNotBlank() && a.summary.isNotBlank())
            for (k in a.earlierKeys + setOfNotNull(a.ownKey)) assertTrue(a.repo, Regex("[0-9a-f]{64}").matches(k))
        }
    }

    @Test fun theBrowsersApkForThisPhone() {
        val names = arrayOf("EtesianBrowser-162.0.2-arm64.apk", "EtesianBrowser-162.0.2-arm64.apk.sha256", "EtesianBrowser-162.0.2-x86_64.apk", "EtesianBrowser-162.0.2-x86_64.apk.sha256")
        fun apk(vararg abis: String) = GithubRules.pick(listOf(release("v162.0.2", 1, *names)), false, abis.toList())?.apk?.name
        assertEquals("EtesianBrowser-162.0.2-arm64.apk", apk("arm64-v8a", "armeabi-v7a", "armeabi"))
        assertEquals("EtesianBrowser-162.0.2-x86_64.apk", apk("x86_64", "arm64-v8a"))
        assertNull(apk("armeabi-v7a", "armeabi"))
    }

    @Test fun anotherCataloguesCopyStaysWithIt() {
        // not installed, or installed from GitHub: GitHub's entry
        assertFalse(GithubRules.otherCatalogueWins(listOf("gh"), listOf("fd"), null))
        assertFalse(GithubRules.otherCatalogueWins(listOf("gh"), listOf("fd"), setOf("gh")))
        // installed with the other catalogue's key: only that one can update it
        assertTrue(GithubRules.otherCatalogueWins(listOf("gh"), listOf("fd"), setOf("fd")))
        // GitHub's release wasn't read yet: nothing to compare, GitHub's entry stays
        assertFalse(GithubRules.otherCatalogueWins(emptyList(), listOf("fd"), setOf("fd")))
    }

    @Test fun rateLimit() {
        assertNull(GithubRules.rateLimited(200, "59", "100", null, 5))
        assertNull(GithubRules.rateLimited(403, "12", "100", null, 5))
        assertNull(GithubRules.rateLimited(404, "0", "100", null, 5))
        assertEquals(100_000L, GithubRules.rateLimited(403, "0", "100", null, 5))
        assertEquals(30_005L, GithubRules.rateLimited(429, null, null, "30", 5))
        assertEquals(3_600_005L, GithubRules.rateLimited(429, null, null, null, 5))
    }

    @Test fun releaseNotes() {
        assertEquals(
            "<b>Fixes</b><br>• a &lt;b&gt; <b>bold</b><br>see <a href=\"https://x.org/a\">this</a>",
            GithubRules.notesHtml("## Fixes\n* a <b> **bold**\nsee [this](https://x.org/a)\n"),
        )
    }

    @Test fun whatUpdatesByItself() {
        assertTrue(AutoUpdate.updates(etesianApp = true, etesian = true, others = false))
        assertFalse(AutoUpdate.updates(etesianApp = false, etesian = true, others = false))
        assertTrue(AutoUpdate.updates(etesianApp = false, etesian = false, others = true))
        assertFalse(AutoUpdate.updates(etesianApp = true, etesian = false, others = true))
    }
}
