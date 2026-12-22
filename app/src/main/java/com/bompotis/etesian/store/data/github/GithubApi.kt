package com.bompotis.etesian.store.data.github

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/** One GET: what the Store asks GitHub, and tests answer themselves. */
fun interface Fetcher {
    class Response(val code: Int, val body: String, val headers: Map<String, String>) {
        fun header(name: String): String? = headers[name.lowercase()]
    }

    fun get(url: String, headers: Map<String, String>): Response
}

/** HTTPS only, as everything the Store fetches. */
object HttpsFetcher : Fetcher {
    override fun get(url: String, headers: Map<String, String>): Fetcher.Response {
        if (!url.startsWith("https://") && !TestHook.allows(url)) throw IOException("Refusing non-HTTPS URL $url")
        return plain(url, headers)
    }

    /** The request itself; tests call it against a server on this machine. */
    fun plain(url: String, headers: Map<String, String>): Fetcher.Response {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val body = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            val h = c.headerFields.filterKeys { it != null }.map { (k, v) -> k.lowercase() to v.joinToString(",") }.toMap()
            return Fetcher.Response(code, body, h)
        } finally {
            c.disconnect()
        }
    }
}

/**
 * GitHub's public API, without an account: sixty requests an hour for one address. So every request carries the ETag
 * of the last answer, and GitHub's "not changed" (which it doesn't count) leaves what the Store has. A token, when the
 * user gave one, raises the limit.
 */
class GithubApi(
    private val fetcher: Fetcher = HttpsFetcher,
    private val base: () -> String = { TestHook.githubBase ?: "https://api.github.com" },
    private val now: () -> Long = System::currentTimeMillis,
) {
    sealed class Result {
        class Releases(val json: String, val list: List<Release>, val etag: String?) : Result()
        object NotChanged : Result()
        object NotFound : Result()
        /** GitHub takes no more requests until [until] (milliseconds). */
        class RateLimited(val until: Long) : Result()
        class Failed(val message: String) : Result()
    }

    private fun headers(etag: String?, token: String?) = buildMap {
        put("Accept", "application/vnd.github+json")
        put("X-GitHub-Api-Version", "2022-11-28")
        put("User-Agent", "EtesianStore")
        if (!etag.isNullOrEmpty()) put("If-None-Match", etag)
        if (!token.isNullOrBlank()) put("Authorization", "Bearer ${token.trim()}")
    }

    fun releases(repo: String, etag: String?, token: String?): Result {
        val r = try {
            fetcher.get("${base()}/repos/$repo/releases?per_page=20", headers(etag, token))
        } catch (e: IOException) {
            return Result.Failed(e.message ?: e.javaClass.simpleName)
        }
        GithubRules.rateLimited(r.code, r.header("x-ratelimit-remaining"), r.header("x-ratelimit-reset"), r.header("retry-after"), now())
            ?.let { return Result.RateLimited(it) }
        return when (r.code) {
            304 -> Result.NotChanged
            200 -> try {
                Result.Releases(r.body, GithubRules.parse(r.body), r.header("etag"))
            } catch (e: Exception) {
                Result.Failed("GitHub's answer can't be read")
            }
            404 -> Result.NotFound
            401 -> Result.Failed("GitHub refused the token")
            else -> Result.Failed("GitHub answered ${r.code}")
        }
    }

    /** The repository's own one-line description; empty when it has none or can't be asked now. */
    fun description(repo: String, token: String?): String = try {
        val r = fetcher.get("${base()}/repos/$repo", headers(null, token))
        if (r.code == 200) JSONObject(r.body).optString("description").takeUnless { it == "null" }.orEmpty() else ""
    } catch (e: Exception) {
        ""
    }

    /** A small text file of a release (its .sha256). */
    fun text(url: String): String? = try {
        fetcher.get(url, mapOf("User-Agent" to "EtesianStore", "Accept" to "application/octet-stream"))
            .takeIf { it.code == 200 }?.body
    } catch (e: Exception) {
        null
    }
}
