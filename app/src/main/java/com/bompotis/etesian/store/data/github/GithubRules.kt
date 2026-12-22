package com.bompotis.etesian.store.data.github

import org.json.JSONArray

/** A release of a GitHub repository, as its API lists it. */
class Release(
    val id: Long,
    val tag: String,
    val name: String,
    val notes: String,
    val prerelease: Boolean,
    val draft: Boolean,
    /** Milliseconds since 1970; 0 when the API gave none. */
    val published: Long,
    val assets: List<Asset>,
)

class Asset(val id: Long, val name: String, val size: Long, val url: String)

/** The APK of a release that this phone installs, and the file with its SHA-256 when the release has one. */
class Pick(val release: Release, val apk: Asset, val sha256: Asset?)

/**
 * What the Store decides about GitHub releases, free of Android so it is tested as it is (GithubRulesTest): which
 * repository the user meant, which release and which of its files to take, whether a tag is the installed version,
 * and whether a release's signing key is one the Store accepts.
 */
object GithubRules {
    private val ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86", "arm64", "armv7", "armeabi", "aarch64", "amd64")
    /** The names releases use for one ABI. */
    private val SAME = mapOf(
        "arm64-v8a" to setOf("arm64-v8a", "arm64", "aarch64"),
        "armeabi-v7a" to setOf("armeabi-v7a", "armv7", "armeabi"),
        "x86_64" to setOf("x86_64", "amd64"),
        "x86" to setOf("x86"),
    )

    /** "owner/repo" from what the user typed or shared: that, a github.com address of it, or one of its pages. */
    fun repo(input: String): String? {
        val t = input.trim().removeSuffix("/")
            .replace(Regex("^(https?://)?(www\\.)?github\\.com/", RegexOption.IGNORE_CASE), "")
        val parts = t.split("/")
        if (parts.size < 2 || t.contains("://") || t.contains(" ")) return null
        val owner = parts[0]
        val name = parts[1].removeSuffix(".git")
        val ok = Regex("[A-Za-z0-9._-]+")
        if (!ok.matches(owner) || !ok.matches(name) || name == "." || name == "..") return null
        // "host.tld/x" is some other site, not an owner: GitHub owners have no dots.
        if (owner.contains('.')) return null
        return "$owner/$name"
    }

    fun parse(json: String): List<Release> {
        val a = JSONArray(json)
        return (0 until a.length()).map { a.getJSONObject(it) }.map { r ->
            val assets = r.optJSONArray("assets") ?: JSONArray()
            Release(
                id = r.optLong("id"),
                tag = r.optString("tag_name"),
                name = r.optString("name").takeUnless { it == "null" }.orEmpty(),
                notes = r.optString("body").takeUnless { it == "null" }.orEmpty(),
                prerelease = r.optBoolean("prerelease"),
                draft = r.optBoolean("draft"),
                published = time(r.optString("published_at")),
                assets = (0 until assets.length()).map { assets.getJSONObject(it) }.map {
                    Asset(it.optLong("id"), it.optString("name"), it.optLong("size"), it.optString("browser_download_url"))
                },
            )
        }
    }

    private fun time(iso: String): Long = runCatching { java.time.Instant.parse(iso).toEpochMilli() }.getOrDefault(0)

    /**
     * The newest release that has an APK for this phone ([abis], best first): no drafts, pre-releases only when
     * [prereleases]. Among its APKs: one for the phone's ABI, else a universal one or one that names no ABI; never one
     * built for another ABI. A debug build only when there is nothing else.
     */
    fun pick(releases: List<Release>, prereleases: Boolean, abis: List<String>): Pick? {
        for (r in releases.filter { !it.draft && (prereleases || !it.prerelease) }.sortedByDescending { it.published }) {
            val apk = r.assets.filter { it.name.endsWith(".apk", ignoreCase = true) && (it.url.startsWith("https://") || TestHook.allows(it.url)) }
                .mapNotNull { a -> rank(a.name, abis)?.let { it to a } }
                .minWithOrNull(compareBy({ it.first }, { it.second.name.length }, { it.second.name }))?.second ?: continue
            val sha = r.assets.firstOrNull { s ->
                s.name.equals(apk.name + ".sha256", true) || s.name.equals(apk.name + ".sha256sum", true)
            }
            return Pick(r, apk, sha)
        }
        return null
    }

    /** Lower is better; null: not for this phone. */
    private fun rank(name: String, abis: List<String>): Int? {
        val n = name.lowercase()
        // Longest first, so "x86_64" is not read as "x86" and "arm64-v8a" not as "arm64".
        val named = ABIS.sortedByDescending { it.length }.firstOrNull { abi ->
            Regex("(^|[^a-z0-9])" + Regex.escape(abi) + "([^a-z0-9]|$)").containsMatchIn(n)
        }
        val debug = if (Regex("(^|[^a-z])debug([^a-z]|$)").containsMatchIn(n)) 100 else 0
        if (named == null) return debug + if (n.contains("universal")) abis.size else abis.size + 1
        val i = abis.indexOfFirst { phone -> SAME[phone]?.contains(named) == true }
        return if (i < 0) null else debug + i
    }

    /** The numbers of a version or tag ("v1.2.3", "release-1.2", "1.2.3-beta1"): null when it has none up front. */
    fun numbers(version: String): List<Int>? {
        val t = version.trim().replace(Regex("^[^0-9]*"), "")
        val m = Regex("^[0-9]+(\\.[0-9]+)*").find(t) ?: return null
        return m.value.split(".").map { it.toIntOrNull() ?: return null }
    }

    /** True when a release's [tag] is the version on the phone, so its APK needn't be fetched to know. */
    fun sameVersion(tag: String, installedVersionName: String?): Boolean {
        installedVersionName ?: return false
        val strip = { s: String -> s.trim().removePrefix("v").removePrefix("V") }
        if (strip(tag) == strip(installedVersionName)) return true
        val a = numbers(tag) ?: return false
        val b = numbers(installedVersionName) ?: return false
        // "1.2" and "1.2.0" are one version; a suffix ("-beta") makes them differ.
        val pad = { l: List<Int> -> l.dropLastWhile { it == 0 } }
        val suffix = { s: String -> strip(s).replace(Regex("^[^0-9]*[0-9.]*"), "") }
        return pad(a) == pad(b) && suffix(tag) == suffix(installedVersionName)
    }

    /** The SHA-256 a release publishes for [apk]: the 64 hex digits of its line, or the only ones in the file. */
    fun sha256(file: String, apk: String): String? {
        val hex = Regex("\\b[0-9a-fA-F]{64}\\b")
        val lines = file.lines().filter { hex.containsMatchIn(it) }
        val line = lines.firstOrNull { it.contains(apk) } ?: lines.singleOrNull() ?: return null
        return hex.find(line)?.value?.lowercase()
    }

    class Signer(val accepted: Boolean, val pins: Set<String>)

    /**
     * Whether an APK's key is one the Store accepts for this app. [pins] are the keys accepted so far (the Etesian app
     * key for Etesian's own apps, else the key of the first release installed or looked at; empty: none yet, so this
     * one is trusted and kept). [current] signs the APK; [history] are the keys it proves it replaced (Android's key
     * rotation). A key that was never accepted and proves no link to one that was is refused.
     */
    fun signer(pins: Set<String>, current: String, history: List<String>): Signer {
        val c = current.lowercase()
        val p = pins.map { it.lowercase() }.toSet()
        return when {
            c.isEmpty() -> Signer(false, p)
            p.isEmpty() || c in p -> Signer(true, p + c)
            history.any { it.lowercase() in p } -> Signer(true, p + c)
            else -> Signer(false, p)
        }
    }

    /**
     * GitHub's answer when it will take no more requests for now: the time to try again (milliseconds), from its
     * Retry-After or its rate limit's reset, else an hour from [now]. Null: the answer is no rate limit.
     */
    fun rateLimited(code: Int, remaining: String?, reset: String?, retryAfter: String?, now: Long): Long? {
        if (code != 403 && code != 429) return null
        if (code == 403 && remaining != "0" && retryAfter == null) return null
        retryAfter?.toLongOrNull()?.let { return now + it * 1000 }
        return reset?.toLongOrNull()?.let { it * 1000 } ?: (now + 3600_000)
    }

    /**
     * Whether a release's APK must be fetched and read to know what it is. Not when it is the one already read
     * ([asset] == [read]); not for an app that isn't on the phone (it is read when it is installed) or whose installed
     * version the [tag] names. Always for a repository whose app isn't known yet ([packageKnown] false).
     */
    fun mustRead(asset: Long, read: Long?, packageKnown: Boolean, installed: Boolean, installedVersionName: String?, tag: String): Boolean = when {
        asset == read -> false
        !packageKnown -> true
        !installed -> false
        else -> !sameVersion(tag, installedVersionName)
    }

    /**
     * An app found both in a GitHub repository and in another catalogue comes from GitHub (the user added it, or it is
     * Etesian's own), unless the copy on the phone is signed with the other catalogue's key and not with GitHub's:
     * then only the other one can update it.
     */
    fun otherCatalogueWins(github: List<String>, other: List<String>, installed: Set<String>?): Boolean {
        installed ?: return false
        val has = { l: List<String> -> l.any { it.lowercase() in installed } }
        return github.isNotEmpty() && !has(github) && has(other)
    }

    /** Release notes (GitHub's Markdown) as the plain lines the app page shows. */
    fun notesHtml(notes: String): String = notes.trim().lines().map { it.trim() }
        // one empty line between paragraphs at most
        .fold(mutableListOf<String>()) { l, x -> if (x.isNotEmpty() || l.lastOrNull()?.isNotEmpty() == true) l += x; l }
        .joinToString("<br>") { l ->
        val t = l.trim()
        val text = when {
            t.startsWith("#") -> "<b>" + esc(t.trimStart('#').trim()) + "</b>"
            t.startsWith("* ") || t.startsWith("- ") -> "• " + esc(t.drop(2))
            else -> esc(t)
        }
        text.replace(Regex("\\*\\*(.+?)\\*\\*"), "<b>$1</b>").replace(Regex("\\[([^\\]]+)]\\((https://[^)\\s]+)\\)"), "<a href=\"$2\">$1</a>")
    }

    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
