package com.bompotis.etesian.store

import com.bompotis.etesian.store.data.github.Fetcher
import com.bompotis.etesian.store.data.github.GithubApi
import com.bompotis.etesian.store.data.github.HttpsFetcher
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The Store against a GitHub API of its own on this machine: the real requests and headers, answers the test sets. */
class GithubApiTest {
    private lateinit var server: HttpServer
    private lateinit var api: GithubApi
    private val seen = mutableListOf<Map<String, String>>()
    private var limited = false
    private var body = """[{"id":1,"tag_name":"v1.0.0","prerelease":false,"draft":false,"published_at":"2026-12-01T10:00:00Z",
        "assets":[{"id":10,"name":"app.apk","size":3,"browser_download_url":"https://github.com/o/r/releases/download/v1.0.0/app.apk"}]}]"""

    @Before fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x ->
            seen += x.requestHeaders.map { (k, v) -> k.lowercase() to v.joinToString(",") }.toMap() + ("path" to x.requestURI.toString())
            val etag = "\"" + body.hashCode() + "\""
            fun send(code: Int, text: String, headers: Map<String, String> = emptyMap()) {
                headers.forEach { (k, v) -> x.responseHeaders.add(k, v) }
                val b = text.toByteArray()
                if (code == 304) x.sendResponseHeaders(304, -1) else { x.sendResponseHeaders(code, b.size.toLong()); x.responseBody.write(b) }
                x.close()
            }
            val path = x.requestURI.path
            when {
                limited -> send(403, """{"message":"API rate limit exceeded"}""", mapOf("X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to "2000"))
                path == "/repos/o/r/releases" && x.requestHeaders.getFirst("If-None-Match") == etag -> send(304, "")
                path == "/repos/o/r/releases" -> send(200, body, mapOf("ETag" to etag))
                path == "/repos/o/r" -> send(200, """{"description":"An app"}""")
                path == "/sha" -> send(200, "abc  app.apk\n")
                path == "/repos/o/broken/releases" -> send(200, "<html>")
                else -> send(404, """{"message":"Not Found"}""")
            }
        }
        server.start()
        // Plain HTTP only here: the Store's own fetcher refuses anything but HTTPS (checked below).
        api = GithubApi(Fetcher { url, headers -> HttpsFetcher.plain(url, headers) }, { "http://127.0.0.1:${server.address.port}" }) { 1000 }
    }

    @After fun stop() = server.stop(0)

    @Test fun readsReleasesAndThenOnlyAsksWhetherTheyChanged() {
        val first = api.releases("o/r", null, null) as GithubApi.Result.Releases
        assertEquals("v1.0.0", first.list.single().tag)
        assertEquals(null, seen.last()["if-none-match"])
        assertEquals("/repos/o/r/releases?per_page=20", seen.last()["path"])
        assertEquals("application/vnd.github+json", seen.last()["accept"])
        // the same again: GitHub says "not changed", which it doesn't count
        assertTrue(api.releases("o/r", first.etag, null) is GithubApi.Result.NotChanged)
        assertEquals(first.etag, seen.last()["if-none-match"])
        // a new release: read again, with a new ETag
        body = body.replace("v1.0.0", "v1.1.0")
        val second = api.releases("o/r", first.etag, null) as GithubApi.Result.Releases
        assertEquals("v1.1.0", second.list.single().tag)
        assertTrue(second.etag != first.etag)
    }

    @Test fun sendsTheTokenOnlyWhenThereIsOne() {
        api.releases("o/r", null, null)
        assertNull(seen.last()["authorization"])
        api.releases("o/r", null, " ")
        assertNull(seen.last()["authorization"])
        api.releases("o/r", null, " abc ")
        assertEquals("Bearer abc", seen.last()["authorization"])
    }

    @Test fun saysWhenGithubTakesNoMore() {
        limited = true
        val r = api.releases("o/r", null, null) as GithubApi.Result.RateLimited
        assertEquals(2_000_000L, r.until)
    }

    @Test fun aMissingRepositoryAndABrokenAnswer() {
        assertTrue(api.releases("o/none", null, null) is GithubApi.Result.NotFound)
        assertTrue(api.releases("o/broken", null, null) is GithubApi.Result.Failed)
    }

    @Test fun anUnreachableGithubIsAFailureNotACrash() {
        val dead = GithubApi(Fetcher { url, headers -> HttpsFetcher.plain(url, headers) }, { "http://127.0.0.1:1" })
        assertTrue(dead.releases("o/r", null, null) is GithubApi.Result.Failed)
        assertEquals("", dead.description("o/r", null))
        assertNull(dead.text("http://127.0.0.1:1/sha"))
    }

    @Test fun descriptionAndSmallFiles() {
        assertEquals("An app", api.description("o/r", null))
        assertEquals("", api.description("o/none", null))
        assertEquals("abc  app.apk\n", api.text("http://127.0.0.1:${server.address.port}/sha"))
        assertNull(api.text("http://127.0.0.1:${server.address.port}/none"))
    }

    @Test fun theStoresOwnFetcherRefusesPlainHttp() {
        val real = GithubApi(base = { "http://127.0.0.1:${server.address.port}" })
        assertTrue(real.releases("o/r", null, null) is GithubApi.Result.Failed)
        assertTrue(seen.isEmpty())
    }
}
