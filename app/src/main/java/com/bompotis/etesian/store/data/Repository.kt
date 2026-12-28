package com.bompotis.etesian.store.data

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import com.bompotis.etesian.store.ChangeBus
import com.bompotis.etesian.store.data.github.GithubRules
import com.bompotis.etesian.store.data.github.GithubSource
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The repositories' apps ([Repos], in priority order). A repository's index is only accepted when its entry.jar is
 * signed by the repository's key and index-v2.json matches the SHA-256 that entry.json pins. Each verified index is
 * cached in filesDir and checked again against its cached entry on load; [index] is them merged, the first repository
 * winning for an app found in more than one.
 */
class Repository(private val context: Context, private val scope: CoroutineScope) {
    companion object {
        const val BASE = Repos.FDROID
        private const val TAG = "EtesianStore"
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val KEY_LAST_CHECK = "last_check"
        /** How often to look for new apps on its own: 1 (daily), 7 (weekly) or 0 (only when asked). */
        const val KEY_INTERVAL = "check_days"
        /** True: looks on its own only on an unmetered network. */
        const val KEY_WIFI_ONLY = "wifi_only"
    }

    private val prefs = context.getSharedPreferences("repo", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val loaded: MutableMap<String, RepoIndex> = java.util.concurrent.ConcurrentHashMap()
    /** Apps from GitHub repositories' releases: Etesian's own, and the ones the user added. */
    val github = GithubSource(context)

    @Volatile var index: RepoIndex? = null
        private set
    @Volatile var busy = false
        private set
    @Volatile var error: String? = null
        private set
    /** Per repository: the last error ("" when it was read fine), for the settings. */
    val status = java.util.concurrent.ConcurrentHashMap<String, String>()

    var intervalDays: Int
        get() = prefs.getInt(KEY_INTERVAL, 1)
        set(v) { prefs.edit().putInt(KEY_INTERVAL, v).apply() }
    var wifiOnly: Boolean
        get() = prefs.getBoolean(KEY_WIFI_ONLY, false)
        set(v) { prefs.edit().putBoolean(KEY_WIFI_ONLY, v).apply() }

    /** When the repositories were last read, 0 for never. */
    val lastRead: Long get() = prefs.getLong(KEY_LAST_CHECK, 0)

    private fun dir(r: Repo) = File(context.filesDir, r.folder).apply { mkdirs() }

    fun start(): Job = scope.launch {
        mutex.withLock {
            busy = true
            ChangeBus.post(ChangeBus.INDEX)
            try {
                github.load()
                Repos.list(context).filter { it.enabled }.forEach { r -> loadCached(r)?.let { loaded[r.address] = it } }
                merge()
            } finally {
                busy = false
                ChangeBus.post(ChangeBus.INDEX)
            }
        }
        refresh(force = false)
    }

    /** The GitHub list changed in the settings: asks GitHub at once, whatever the schedule. */
    fun reloadGithub(): Job = scope.launch {
        mutex.withLock {
            busy = true
            merge()
            ChangeBus.post(ChangeBus.INDEX)
            try {
                val ctx = coroutineContext
                githubFailed = github.refresh(mayDownload = true, cancelled = { !ctx.isActive })
                merge()
                error = if (githubFailed.isEmpty()) null else githubNames().joinToString()
            } finally {
                busy = false
                ChangeBus.post(ChangeBus.INDEX)
            }
        }
    }

    private var githubFailed: List<String> = emptyList()
    /** For the message: by name while they are few; when it is most of them, GitHub itself is what couldn't be read. */
    private fun githubNames(): List<String> = if (githubFailed.size > 3) listOf("GitHub") else githubFailed
    private val metered: Boolean get() = context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    /** The list changed in the settings: shows what is cached at once, then fetches what is new. */
    fun reload(): Job = scope.launch {
        mutex.withLock {
            val on = Repos.list(context).filter { it.enabled }
            loaded.keys.retainAll(on.map { it.address }.toSet())
            on.filter { it.address !in loaded }.forEach { r -> loadCached(r)?.let { loaded[r.address] = it } }
            merge()
            ChangeBus.post(ChangeBus.INDEX)
        }
        refresh(force = false)
    }

    /** Manual refresh with [force]; otherwise as often as the settings say, and on Wi-Fi only if they say so. */
    fun refresh(force: Boolean): Job = scope.launch {
        mutex.withLock {
            val last = prefs.getLong(KEY_LAST_CHECK, 0)
            val now = System.currentTimeMillis()
            val repos = Repos.list(context).filter { it.enabled }
            // A repository just switched on is read at once, whatever the schedule.
            val missing = repos.filter { it.address !in loaded }
            val days = intervalDays
            val due = force || days != 0 && now - last !in 0 until days * DAY_MS &&
                !(wifiOnly && context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered)
            val todo = if (due) repos else missing
            // GitHub's repositories with the others when they are due; a release's APK is only fetched to be read on
            // an unmetered network, or when the user asked.
            val askGithub = due || github.entries().any { github.status(it.repo) == null }
            if (todo.isEmpty() && !askGithub) return@withLock
            busy = true
            error = null
            ChangeBus.post(ChangeBus.INDEX)
            try {
                val failed = mutableListOf<String>()
                for (r in todo) {
                    try {
                        update(r)
                        status[r.address] = ""
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Repository update failed: ${r.address}", e)
                        status[r.address] = e.message ?: e.javaClass.simpleName
                        failed += r.name.ifEmpty { r.address }
                    }
                }
                if (askGithub) {
                    val ctx = coroutineContext
                    githubFailed = github.refresh(mayDownload = force || !metered, cancelled = { !ctx.isActive })
                }
                failed += githubNames()
                merge()
                if (failed.isNotEmpty()) error = failed.joinToString()
                if (due) prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
            } finally {
                busy = false
                ChangeBus.post(ChangeBus.INDEX)
            }
        }
    }

    /** All enabled repositories' apps, the first repository winning; their categories together. */
    private fun merge() {
        val order = Repos.list(context).filter { it.enabled }
        val fromGithub = github.apps()
        if (order.none { it.address in loaded } && fromGithub.isEmpty()) { index = null; return }
        val apps = LinkedHashMap<String, FdroidApp>()
        val cats = LinkedHashMap<String, Category>()
        var ts = 0L
        fromGithub.forEach { a ->
            apps.putIfAbsent(a.packageName, a)
            a.categories.forEach { c -> cats.putIfAbsent(c, Category(c, c)) }
        }
        for (r in order) {
            val i = loaded[r.address] ?: continue
            ts = maxOf(ts, i.timestamp)
            i.apps.forEach { (pkg, a) ->
                val g = apps[pkg]
                if (g == null) apps[pkg] = a
                else if (g.github != null && GithubRules.otherCatalogueWins(g.suggested.signers, a.suggested.signers, installedSigners(pkg))) apps[pkg] = a
            }
            i.categories.forEach { c -> cats.putIfAbsent(c.id, c) }
        }
        index = RepoIndex(ts, apps, cats.values.toList())
    }

    /** The keys of the copy on the phone; null when it isn't installed. */
    private fun installedSigners(pkg: String): Set<String>? = try {
        context.packageManager.getPackageInfo(
            pkg, android.content.pm.PackageManager.PackageInfoFlags.of(android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
        ).signingInfo?.apkContentsSigners?.map { Http.sha256(it.toByteArray()) }?.toSet()
    } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
        null
    }

    private fun loadCached(r: Repo): RepoIndex? {
        val d = dir(r)
        val indexFile = File(d, "index-v2.json"); val entryFile = File(d, "entry.json")
        if (!indexFile.exists() || !entryFile.exists()) return null
        return try {
            val entry = EntryVerifier.parse(entryFile.readText())
            if (Http.sha256(indexFile) != entry.indexSha256) {
                Log.w(TAG, "Cached index doesn't match its entry; discarding")
                indexFile.delete(); entryFile.delete()
                null
            } else IndexParser().parse(indexFile).also { idx -> idx.apps.values.forEach { it.repo = r.address } }
        } catch (e: Exception) {
            Log.w(TAG, "Can't load cached index", e)
            null
        }
    }

    private suspend fun update(r: Repo) {
        val ctx = coroutineContext
        val d = dir(r)
        val indexFile = File(d, "index-v2.json"); val entryFile = File(d, "entry.json")
        val jar = File(d, "entry.jar")
        try {
            Http.download("${r.address}/entry.jar", jar, cancelled = { !ctx.isActive })
            val (entryText, signer) = EntryVerifier.readVerifiedEntry(jar, r.fingerprint)
            if (r.fingerprint.isEmpty()) {
                // First contact with a repository added without its fingerprint: from now on only this key.
                Repos.save(context, Repos.list(context).map { if (it.address == r.address) it.copy(fingerprint = signer) else it })
            }
            val entry = EntryVerifier.parse(entryText)
            val cached = if (entryFile.exists()) runCatching { EntryVerifier.parse(entryFile.readText()) }.getOrNull() else null
            if (cached != null && r.address in loaded && indexFile.exists()) {
                if (cached.indexSha256 == entry.indexSha256) return // unchanged
                if (entry.timestamp < cached.timestamp) {
                    throw SecurityException("Repository offered an older index than the cached one")
                }
            }
            val tmp = File(d, "index-v2.json.new")
            Http.download(
                r.address + entry.indexName, tmp,
                expectedSha256 = entry.indexSha256,
                expectedSize = entry.indexSize,
                cancelled = { !ctx.isActive },
            )
            val parsed = IndexParser().parse(tmp)
            parsed.apps.values.forEach { it.repo = r.address }
            if (!tmp.renameTo(indexFile)) throw java.io.IOException("Can't store index")
            entryFile.writeText(entryText)
            loaded[r.address] = parsed
        } finally {
            jar.delete()
        }
    }

    /** How many apps a repository gave, for the settings; null before it was read. */
    fun count(address: String): Int? = loaded[address]?.apps?.size
}
