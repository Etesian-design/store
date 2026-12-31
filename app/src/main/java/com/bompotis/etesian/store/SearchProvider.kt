package com.bompotis.etesian.store

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Process
import android.os.SystemClock
import com.bompotis.etesian.store.data.FdroidApp
import com.bompotis.etesian.store.data.RepoIndex

/**
 * The catalogue for the phone's own search (Glance): content://com.bompotis.etesian.store.search/apps?q=words&limit=n,
 * the apps that can be installed and are not, best match first ([COLUMNS]). A result opens by market://details?id=…
 * in the Store, where the user installs it: nothing is installed from here. What is in the catalogue tells which
 * repositories the user added, so only apps signed like the Store, and the phone's own, get an answer.
 */
class SearchProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        if (uri.path != "/apps") throw IllegalArgumentException("Unknown URI $uri")
        if (!trusted()) throw SecurityException("The Store's search is for Etesian's apps and the phone's own")
        val out = MatrixCursor(COLUMNS)
        val words = uri.getQueryParameter("q").orEmpty()
        val limit = (uri.getQueryParameter("limit")?.toIntOrNull() ?: 8).coerceIn(1, 50)
        val index = index() ?: return out
        val pm = context!!.packageManager
        found(index, words, limit) { p -> runCatching { pm.getPackageInfo(p, 0) }.isSuccess }.forEach { out.addRow(row(it)) }
        return out
    }

    private fun trusted(): Boolean {
        val uid = Binder.getCallingUid()
        val pm = context!!.packageManager
        return uid == Process.myUid() || pm.checkSignatures(uid, Process.myUid()) == PackageManager.SIGNATURE_MATCH ||
            pm.getPackagesForUid(uid).orEmpty().any { p ->
                runCatching { pm.getApplicationInfo(p, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0 }.getOrDefault(false)
            }
    }

    /** The catalogue; just started, the Store is still reading it. */
    private fun index(): RepoIndex? {
        val repo = StoreApplication.get(context!!).repo
        val end = SystemClock.uptimeMillis() + WAIT_MS
        while (repo.index == null && SystemClock.uptimeMillis() < end) SystemClock.sleep(50)
        return repo.index
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("read-only")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("read-only")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("read-only")

    companion object {
        val COLUMNS = arrayOf("package", "name", "summary", "website")
        private const val WAIT_MS = 6000L

        /**
         * The apps where every one of [words] begins a word of the name or the summary: "otter" is no Plotter, "offline
         * maps" is a map that says it is offline. By its name first: the very name, one that begins so, any word of it.
         */
        fun found(index: RepoIndex, words: String, limit: Int, installed: (String) -> Boolean): List<FdroidApp> {
            val q = split(words)
            if (q.isEmpty()) return emptyList()
            fun has(text: List<String>) = q.all { w -> text.any { it.startsWith(w) } }
            return index.apps.values.mapNotNull { a ->
                val name = split(a.name)
                when {
                    name == q -> 0
                    name.joinToString(" ").startsWith(q.joinToString(" ")) -> 1
                    has(name) -> 2
                    has(name + split(a.summary)) -> 3
                    else -> null
                }?.let { it to a }
            }.sortedWith(compareBy({ it.first }, { it.second.name.lowercase() })).asSequence()
                .map { it.second }.filter { !installed(it.packageName) }.take(limit).toList()
        }

        /** Lower-case words without accents. */
        private fun split(s: String): List<String> = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
            .replace(MARKS, "").lowercase().split(NOT_WORD).filter { it.isNotEmpty() }
        private val MARKS = Regex("\\p{Mn}+")
        private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

        fun row(a: FdroidApp): Array<Any?> = arrayOf(a.packageName, a.name, a.summary, a.webSite.orEmpty())
    }
}
