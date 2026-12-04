package com.bompotis.etesian.store.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * The repositories the Store reads, in priority order (an app found in two comes from the first), as F-Droid's own
 * client keeps them: an address, the SHA-256 of its signing certificate, a name and whether it's on. F-Droid is on;
 * its archive and two well-known repositories are listed off. A repository added without its fingerprint trusts the
 * key it is first signed with, and then only that key.
 */
data class Repo(val address: String, val fingerprint: String, val name: String, val enabled: Boolean) {
    /** A folder name for its cached index; F-Droid's keeps the folder it always had. */
    val folder: String get() = if (address == Repos.FDROID) "fdroid" else "repo-" + Http.sha256(address.toByteArray()).take(12)
}

object Repos {
    const val FDROID = "https://f-droid.org/repo"
    val DEFAULTS = listOf(
        Repo(FDROID, EntryVerifier.FDROID_FINGERPRINT, "F-Droid", true),
        Repo("https://f-droid.org/archive", "43238D512C1E5EB2D6569F4A3AFBF5523418B82E0A3ED1552770ABB9A9C9CCAB", "F-Droid Archive", false),
        Repo("https://apt.izzysoft.de/fdroid/repo", "3BF0D6ABFEAE2F401707B6D966BE743BF0EEE49C2561B9BA39073711F628937A", "IzzyOnDroid", false),
        Repo("https://guardianproject.info/fdroid/repo", "B7C2EEFD8DAC7806AF67DFCD92EB18126BC08312A7F2D6F3862E46013C7A6135", "Guardian Project", false),
    )
    private const val KEY = "repos"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("repo", Context.MODE_PRIVATE)

    fun list(ctx: Context): List<Repo> = prefs(ctx).getString(KEY, null)?.let { parse(it) } ?: DEFAULTS

    fun save(ctx: Context, l: List<Repo>) { prefs(ctx).edit().putString(KEY, json(l)).apply() }

    fun json(l: List<Repo>): String = JSONArray(l.map {
        JSONObject().put("address", it.address).put("fingerprint", it.fingerprint).put("name", it.name).put("enabled", it.enabled)
    }).toString()

    fun parse(s: String): List<Repo> = runCatching {
        val a = JSONArray(s)
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            Repo(it.getString("address"), it.optString("fingerprint"), it.optString("name"), it.optBoolean("enabled", true))
        }
    }.getOrDefault(DEFAULTS)

    /**
     * What the user typed or shared: "https://host/repo", "…/repo?fingerprint=AB…", or an fdroidrepos:// link. Returns
     * the address and the fingerprint (a separate [fingerprint] wins), or null when it isn't a web address.
     */
    fun fromInput(input: String, fingerprint: String = ""): Pair<String, String>? {
        val t = input.trim().replace(Regex("^fdroidrepos?://"), "https://")
        val u = runCatching { Uri.parse(t) }.getOrNull() ?: return null
        if (u.scheme != "https" && u.scheme != "http" || u.host.isNullOrEmpty()) return null
        val fp = fingerprint.ifBlank { u.getQueryParameter("fingerprint").orEmpty() }.replace(Regex("[^0-9A-Fa-f]"), "").uppercase()
        if (fp.isNotEmpty() && fp.length != 64) return null
        val address = u.buildUpon().clearQuery().fragment(null).build().toString().trimEnd('/')
        return address to fp
    }
}
