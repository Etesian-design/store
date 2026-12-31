package com.bompotis.etesian.store.data.github

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import com.bompotis.etesian.store.data.FdroidApp
import com.bompotis.etesian.store.data.Http
import com.bompotis.etesian.store.data.Version
import com.bompotis.etesian.store.ui.ImageLoader
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * Apps from GitHub repositories, the way Obtainium takes them: a repository's newest release with an APK for this
 * phone is its app. Etesian's own repositories ([Etesian]) are always there; the user adds others in the settings.
 *
 * What an APK is (its package, version, name, icon, signing key) is only known from the APK itself, so it is fetched
 * and read when the repository is added, when a release may be an update of an installed app, and when it is
 * installed. The key is checked every time ([GithubRules.signer]); a release signed with another key than the app's
 * earlier ones, with no proof of a key rotation, is refused and the app stays at what it was.
 */
class GithubSource(
    private val context: Context,
    private val api: GithubApi = GithubApi(),
    private val abis: List<String> = Build.SUPPORTED_ABIS.toList(),
) {
    /** A repository in the list: Etesian's own ([etesian]) or one the user added. */
    class Entry(val repo: String, val etesian: Etesian.App?, val prereleases: Boolean)

    /** What was read from an APK. */
    class Read(
        val asset: Long, val tag: String, val versionName: String, val versionCode: Long, val sha256: String,
        val size: Long, val minSdk: Int, val permissions: List<String>, val signers: List<String>,
    )

    private class State {
        var etag: String? = null
        var releases: String? = null
        var description: String = ""
        var packageName: String? = null
        var label: String? = null
        var icon: String? = null
        var pins: Set<String> = emptySet()
        var read: Read? = null
        /** The APKs of releases that were refused (another key, another app): not fetched again. */
        var refused: Set<Long> = emptySet()
        /** Why the newest of them was refused, for the settings: the app stays at the release before it. */
        var refusedWhy: String = ""
        var error: String = ""
    }

    companion object {
        private const val TAG = "EtesianStore"
        private const val KEY_REPOS = "repos"
        private const val KEY_TOKEN = "token"
        private const val KEEP_APK_MS = 3L * 24 * 60 * 60 * 1000
        const val CATEGORY = "Etesian"
        /** An icon's file. Until 0.1.0 it was ".png", cut to the phone's shape: our own apps don't use those any more. */
        private const val SQUARE = "-square.png"

        /** The token has a file of its own, which stays out of backups (res/xml/data_extraction_rules.xml). Until 0.3.1 it was in "github". */
        internal fun secrets(ctx: Context): SharedPreferences {
            val to = ctx.getSharedPreferences("secrets", Context.MODE_PRIVATE)
            val from = ctx.getSharedPreferences("github", Context.MODE_PRIVATE)
            from.getString(KEY_TOKEN, null)?.let { if (to.edit().putString(KEY_TOKEN, it).commit()) from.edit().remove(KEY_TOKEN).commit() }
            return to
        }
    }

    private val prefs = context.getSharedPreferences("github", Context.MODE_PRIVATE)
    private val secrets = secrets(context)
    private val dir = File(context.filesDir, "github").apply { mkdirs() }
    private val apks = File(context.cacheDir, "github-apks").apply { mkdirs() }
    private val states = ConcurrentHashMap<String, State>()

    var token: String
        get() = secrets.getString(KEY_TOKEN, "").orEmpty()
        set(v) { secrets.edit().putString(KEY_TOKEN, v.trim()).apply() }

    // ---- the list ----

    private fun added(): List<Entry> = runCatching {
        val a = JSONArray(prefs.getString(KEY_REPOS, "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { Entry(it.getString("repo"), null, it.optBoolean("prereleases")) }
            // added by the user before it joined Etesian's own: it is there once
            .filter { Etesian.app(it.repo) == null }
    }.getOrDefault(emptyList())

    private fun saveAdded(l: List<Entry>) = prefs.edit().putString(
        KEY_REPOS, JSONArray(l.map { JSONObject().put("repo", it.repo).put("prereleases", it.prereleases) }).toString(),
    ).apply()

    private fun prereleases(repo: String) = prefs.getBoolean("pre:" + repo.lowercase(), false)

    /** Etesian's own first, then the user's in the order they were added. */
    fun entries(): List<Entry> = Etesian.APPS.map { Entry(it.repo, it, prereleases(it.repo)) } + added()

    fun userEntries(): List<Entry> = added()

    /** False when it is already in the list. */
    fun add(repo: String): Boolean {
        if (entries().any { it.repo.equals(repo, ignoreCase = true) }) return false
        saveAdded(added() + Entry(repo, null, false))
        return true
    }

    fun remove(repo: String) {
        saveAdded(added().filterNot { it.repo.equals(repo, ignoreCase = true) })
        states.remove(key(repo))
        File(dir, key(repo) + ".json").delete()
        for (png in listOf(SQUARE, ".png")) File(dir, key(repo) + png).delete()
    }

    fun setPrereleases(repo: String, on: Boolean) {
        if (Etesian.app(repo) != null) prefs.edit().putBoolean("pre:" + repo.lowercase(), on).apply()
        else saveAdded(added().map { if (it.repo.equals(repo, ignoreCase = true)) Entry(it.repo, null, on) else it })
    }

    /** "" when it was read fine, else why not; null before it was asked. */
    fun status(repo: String): String? = states[key(repo)]?.let { s -> if (s.releases == null && s.error.isEmpty()) null else s.error }

    fun appName(repo: String): String? = states[key(repo)]?.label

    /** A release that was refused and why; "" when none was. */
    fun refused(repo: String): String = states[key(repo)]?.refusedWhy.orEmpty()

    /** True when the repository was read and has an app for this phone. */
    fun hasApp(repo: String): Boolean = entries().firstOrNull { it.repo == repo }?.let { pick(it, state(it)) } != null

    private fun key(repo: String) = repo.lowercase().replace('/', '_')

    // ---- what is kept ----

    fun load() {
        for (e in entries()) {
            val f = File(dir, key(e.repo) + ".json")
            if (f.exists()) runCatching { states[key(e.repo)] = fromJson(JSONObject(f.readText())) }
        }
        val now = System.currentTimeMillis()
        apks.listFiles()?.filter { now - it.lastModified() > KEEP_APK_MS || it.name.endsWith(".part") }?.forEach { it.delete() }
    }

    private fun state(e: Entry): State = states.getOrPut(key(e.repo)) { State() }

    private fun save(e: Entry, s: State) {
        val f = File(dir, key(e.repo) + ".json")
        val tmp = File(f.path + ".new")
        tmp.writeText(toJson(s).toString())
        tmp.renameTo(f)
    }

    private fun toJson(s: State) = JSONObject().apply {
        put("etag", s.etag); put("releases", s.releases); put("description", s.description)
        put("package", s.packageName); put("label", s.label); put("icon", s.icon)
        put("pins", JSONArray(s.pins.toList())); put("refused", JSONArray(s.refused.toList())); put("refusedWhy", s.refusedWhy)
        s.read?.let { r ->
            put("read", JSONObject().apply {
                put("asset", r.asset); put("tag", r.tag); put("versionName", r.versionName); put("versionCode", r.versionCode)
                put("sha256", r.sha256); put("size", r.size); put("minSdk", r.minSdk)
                put("permissions", JSONArray(r.permissions)); put("signers", JSONArray(r.signers))
            })
        }
    }

    private fun strings(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }

    private fun fromJson(o: JSONObject) = State().apply {
        etag = o.optString("etag").ifEmpty { null }
        releases = o.optString("releases").ifEmpty { null }
        description = o.optString("description")
        packageName = o.optString("package").ifEmpty { null }
        label = o.optString("label").ifEmpty { null }
        icon = o.optString("icon").ifEmpty { null }
        pins = strings(o.optJSONArray("pins")).toSet()
        refusedWhy = o.optString("refusedWhy")
        refused = o.optJSONArray("refused")?.let { a -> (0 until a.length()).map { a.getLong(it) }.toSet() }.orEmpty()
        read = o.optJSONObject("read")?.let { r ->
            Read(
                r.getLong("asset"), r.getString("tag"), r.getString("versionName"), r.getLong("versionCode"),
                r.getString("sha256"), r.getLong("size"), r.optInt("minSdk"),
                strings(r.optJSONArray("permissions")), strings(r.optJSONArray("signers")),
            )
        }
    }

    // ---- looking for releases ----

    /** The release to offer: the newest with an APK for this phone, unless that one was refused. */
    private fun pick(e: Entry, s: State): Pick? {
        val json = s.releases ?: return null
        val all = runCatching { GithubRules.parse(json) }.getOrNull() ?: return null
        // A refused release is left out: the newest before it is what the app stays at.
        var left = all
        while (true) {
            val p = GithubRules.pick(left, e.prereleases, abis) ?: return null
            if (p.apk.id !in s.refused) return p
            left = left.filter { it.id != p.release.id }
        }
    }

    private fun installed(pkg: String?): PackageInfo? = pkg?.let {
        try {
            context.packageManager.getPackageInfo(it, PackageManager.PackageInfoFlags.of(0))
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }

    /**
     * Asks GitHub for every repository's releases (one request each, not counted when nothing changed), and reads the
     * APK of a release where that is needed to know it ([GithubRules.mustRead]) and [mayDownload] allows. Returns the
     * repositories that couldn't be read, by name.
     */
    fun refresh(mayDownload: Boolean, cancelled: () -> Boolean = { false }): List<String> {
        val failed = mutableListOf<String>()
        for (e in entries()) {
            if (cancelled()) break
            val s = state(e)
            ask(e, s)
            if (s.error.isEmpty()) {
                if (s.description.isEmpty() && e.etesian == null && s.releases != null && s.packageName == null) {
                    s.description = api.description(e.repo, token)
                }
                look(e, s, mayDownload, cancelled)
            }
            if (s.error.isNotEmpty()) failed += e.etesian?.name ?: e.repo
            save(e, s)
        }
        return failed
    }

    /** One request for the repository's releases; why it failed is in the state's error. */
    private fun ask(e: Entry, s: State) {
        when (val r = api.releases(e.repo, s.etag?.takeIf { s.releases != null }, token)) {
            is GithubApi.Result.Releases -> { s.releases = r.json; s.etag = r.etag; s.error = "" }
            is GithubApi.Result.NotChanged -> s.error = ""
            is GithubApi.Result.NotFound ->
                if (e.etesian != null) { s.releases = "[]"; s.etag = null; s.error = "" } else s.error = "GitHub has no such repository, or it is private"
            is GithubApi.Result.RateLimited -> {
                val at = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(r.until))
                s.error = "GitHub takes no more requests from this network until $at" +
                    if (token.isEmpty()) " (a token in the settings raises the limit)" else ""
            }
            is GithubApi.Result.Failed -> s.error = r.message
        }
    }

    /** A release that isn't taken: not what it says, not this app, or signed with a key that isn't accepted. */
    class Refused(why: String) : Exception(why)

    private fun look(e: Entry, s: State, mayDownload: Boolean, cancelled: () -> Boolean) {
        var newestRefused: String? = null
        // A refused release leaves the one before it to look at: a few of them at most in one go.
        for (turn in 0 until 5) {
            val p = pick(e, s)
            if (p == null) {
                // One of Etesian's own apps that isn't released yet is simply not there.
                if (s.releases != null && e.etesian == null) s.error = "Its releases have no APK for this phone"
                break
            }
            if (turn == 0 && s.read?.asset == p.apk.id) s.refusedWhy = ""
            val pkg = s.packageName ?: e.etesian?.packageName
            val info = installed(pkg)
            if (!GithubRules.mustRead(p.apk.id, s.read?.asset, pkg != null, info != null, info?.versionName, p.release.tag)) break
            if (!mayDownload) break
            try {
                read(e, s, p, cancelled) { _, _ -> }
                if (turn == 0) s.refusedWhy = ""
                break
            } catch (x: java.util.concurrent.CancellationException) {
                throw x
            } catch (x: Refused) {
                // Kept in refusedWhy, and the app stays at the release before it.
                Log.w(TAG, "Release of ${e.repo} refused", x)
                if (newestRefused == null) newestRefused = s.refusedWhy
            } catch (x: Exception) {
                Log.w(TAG, "Release of ${e.repo} not read", x)
                s.error = x.message ?: x.javaClass.simpleName
                break
            }
        }
        newestRefused?.let { s.refusedWhy = it }
    }

    private fun apkFile(asset: Long) = File(apks, "$asset.apk")

    /**
     * Fetches the release's APK (unless it is there already) and reads it; what it finds is kept. Throws with the
     * reason when the APK isn't what its release says (its published SHA-256), isn't this repository's app, or is
     * signed with a key that isn't accepted; such a release is then left alone.
     */
    private fun read(e: Entry, s: State, p: Pick, cancelled: () -> Boolean, progress: (Long, Long) -> Unit): File {
        val f = apkFile(p.apk.id)
        val sha = if (f.exists() && f.length() == p.apk.size) Http.sha256(f) else Http.download(
            p.apk.url, f, expectedSize = if (p.apk.size > 0) p.apk.size else -1, cancelled = cancelled, progress = progress,
        )
        fun refuse(why: String): Nothing {
            f.delete()
            s.refused = s.refused + p.apk.id
            s.refusedWhy = "${p.release.tag} was not taken. $why"
            save(e, s)
            throw Refused(why)
        }
        if (p.sha256 != null) {
            val published = api.text(p.sha256.url)?.let { GithubRules.sha256(it, p.apk.name) }
            if (published == null) { f.delete(); throw IOException("The release's SHA-256 file couldn't be read") }
            if (published != sha) refuse("The APK doesn't match the SHA-256 its release gives")
        }
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_PERMISSIONS
        val info = pm.getPackageArchiveInfo(f.path, PackageManager.PackageInfoFlags.of(flags.toLong()))
            ?: refuse("The release's file isn't an Android app")
        val expected = s.packageName ?: e.etesian?.packageName
        if (expected != null && expected != info.packageName) refuse("The release is another app (${info.packageName})")
        val signing = info.signingInfo
        val current = signing?.apkContentsSigners?.singleOrNull()?.let { Http.sha256(it.toByteArray()) }
            ?: refuse("The APK's signature can't be read")
        val history = signing.signingCertificateHistory.orEmpty().map { Http.sha256(it.toByteArray()) }.filter { it != current }
        val pins = s.pins + e.etesian?.let { Etesian.pins(it) }.orEmpty()
        val verdict = GithubRules.signer(pins, current, history)
        if (!verdict.accepted) refuse("The release is signed with another key than this app's earlier releases")
        s.pins = verdict.pins
        s.packageName = info.packageName
        info.applicationInfo?.let { ai ->
            ai.sourceDir = f.path
            ai.publicSourceDir = f.path
            s.label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrNull() ?: s.label
            runCatching {
                val bmp = ImageLoader.square(pm.getApplicationIcon(ai), 192)
                val icon = File(dir, key(e.repo) + SQUARE)
                icon.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                // The release in the name: the picture cache keeps one per address.
                s.icon = "file://" + icon.path + "#" + p.apk.id
            }
        }
        s.read = Read(
            p.apk.id, p.release.tag, info.versionName ?: p.release.tag, info.longVersionCode, sha, f.length(),
            info.applicationInfo?.minSdkVersion ?: 0, info.requestedPermissions?.toList().orEmpty(),
            // Every key the APK answers for: an installed copy signed with an earlier one is updated by it.
            listOf(current) + history,
        )
        s.error = ""
        save(e, s)
        return f
    }

    /** The verified APK of [app]'s release, for the installer. */
    fun prepare(app: FdroidApp, cancelled: () -> Boolean, progress: (Long, Long) -> Unit): File {
        val e = entries().firstOrNull { it.repo == app.github } ?: throw IOException("The repository is no longer in the list")
        val s = state(e)
        if (s.releases == null) {
            // In the list before GitHub could be asked ([unread]): asked now.
            ask(e, s)
            save(e, s)
            if (s.error.isNotEmpty()) throw IOException(s.error)
        }
        val p = pick(e, s) ?: throw IOException("Its releases have no APK for this phone")
        return read(e, s, p, cancelled, progress)
    }

    // ---- as the catalogue shows them ----

    fun apps(): List<FdroidApp> = entries().mapNotNull { e -> app(e, state(e)) }

    /**
     * One of Etesian's own before its releases were read (the first start, or GitHub takes no more requests from
     * this network): what the Store knows of it itself, with no version, so it is never offered as an update.
     */
    private fun unread(repo: String, own: Etesian.App) = FdroidApp(
        packageName = own.packageName, name = own.name, summary = own.summary, description = "",
        author = repo.substringBefore('/'), license = null, webSite = "https://github.com/$repo",
        icon = ImageLoader.OWN + own.icon, categories = listOf(CATEGORY), screenshots = emptyList(), added = 0, lastUpdated = 0,
        suggested = Version("", 0, "", "", 0, 0, emptyList(), emptyList(), 0),
    ).also {
        it.repo = ""
        it.github = repo
        it.etesian = true
    }

    private fun app(e: Entry, s: State): FdroidApp? {
        val pkg = s.packageName ?: e.etesian?.packageName ?: return null
        if (s.releases == null && e.etesian != null) return unread(e.repo, e.etesian)
        val p = pick(e, s) ?: return null
        val read = s.read?.takeIf { it.asset == p.apk.id }
        val version = Version(
            versionName = read?.versionName ?: p.release.tag.removePrefix("v"),
            versionCode = read?.versionCode ?: 0,
            apkName = p.apk.url,
            sha256 = read?.sha256.orEmpty(),
            size = p.apk.size,
            minSdk = read?.minSdk ?: 0,
            permissions = (read ?: s.read)?.permissions.orEmpty(),
            signers = read?.signers.orEmpty(),
            added = p.release.published,
        )
        val summary = e.etesian?.summary ?: s.description
        val notes = p.release.notes.takeIf { it.isNotBlank() }?.let {
            "<b>New in " + GithubRules.esc(p.release.name.ifBlank { p.release.tag }) + "</b><br>" + GithubRules.notesHtml(it)
        }.orEmpty()
        return FdroidApp(
            packageName = pkg,
            name = e.etesian?.name ?: s.label ?: e.repo.substringAfter('/'),
            summary = summary,
            description = notes,
            author = e.repo.substringBefore('/'),
            license = null,
            webSite = "https://github.com/${e.repo}",
            icon = s.icon?.takeIf { e.etesian == null || SQUARE in it } ?: e.etesian?.let { ImageLoader.OWN + it.icon },
            categories = if (e.etesian != null) listOf(CATEGORY) else emptyList(),
            screenshots = emptyList(),
            added = p.release.published,
            lastUpdated = p.release.published,
            suggested = version,
        ).also {
            it.repo = ""
            it.github = e.repo
            it.etesian = e.etesian != null
        }
    }
}
