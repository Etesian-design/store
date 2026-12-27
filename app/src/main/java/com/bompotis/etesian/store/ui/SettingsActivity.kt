package com.bompotis.etesian.store.ui

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import com.bompotis.etesian.store.ChangeBus
import com.bompotis.etesian.store.R
import com.bompotis.etesian.store.StoreApplication
import com.bompotis.etesian.store.data.Repo
import com.bompotis.etesian.store.data.Repos
import com.bompotis.etesian.store.data.github.GithubRules
import com.bompotis.etesian.store.data.github.GithubSource
import com.bompotis.etesian.store.install.AutoUpdate

/**
 * The Store's settings, in its own look (owner 2026-12-04: what F-Droid's client offers). The repositories, in
 * priority order, each on or off, with its address and how many apps it gave; a tap moves one up or removes it. Adding
 * one takes its address and, if known, its fingerprint (a shared repository link carries both). Then when to look
 * for new apps on its own, and whether only on Wi-Fi.
 */
class SettingsActivity : Activity() {
    private companion object {
        const val ADD_GITHUB = "Add a GitHub repository"
        const val TOKEN = "GitHub token"
        const val RULE = "rule"
    }

    private lateinit var content: LinearLayout
    private val store get() = StoreApplication.get(this)
    /** The repository whose actions are open. */
    private var open: String? = null
    private val listener: (Int) -> Unit = { if (it == ChangeBus.INDEX) build() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.PAGE) }
        val header = Ui.Header(this, getString(R.string.settings))
        root.addView(header.view)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, Ui.dp(this@SettingsActivity, 24)) }
        val scroll = ScrollView(this).apply { addView(content); clipToPadding = false }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val toolbar = Ui.Toolbar(this, root)
        setContentView(root)
        Ui.setupWindow(this, root, header.view, toolbar, scroll)
    }

    override fun onStart() { super.onStart(); ChangeBus.add(listener); build() }
    override fun onStop() { ChangeBus.remove(listener); super.onStop() }

    private fun d(v: Int) = Ui.dp(this, v)

    private fun build() {
        content.removeAllViews()
        section("Repositories")
        val repos = Repos.list(this)
        repos.forEachIndexed { i, r -> repoRow(r, i, repos) }
        row("Add a repository", "Its address, and its fingerprint if you have it") { addForm() }

        section("GitHub repositories")
        val github = store.repo.github
        github.entries().forEach { githubRow(it) }
        row(ADD_GITHUB, "An app's repository: its newest release with an APK is installed and kept up to date") { githubForm() }
        row(TOKEN, if (github.token.isEmpty()) "Optional. GitHub answers sixty requests an hour without one" else "Set") { tokenForm() }

        section("Updating apps by itself")
        val auto = AutoUpdate.Settings(this)
        fun autoRow(title: String, sub: String?, on: Boolean, set: (Boolean) -> Unit) {
            val sw = switch(on, title) { set(it); AutoUpdate.schedule(this) }
            // The whole row is the switch.
            row(title, sub, end = sw) { sw.toggle() }
        }
        autoRow("Etesian apps", "Glance, Store and the others, from their own repositories", auto.etesian) { auto.etesian = it }
        autoRow("Other apps", null, auto.others) { auto.others = it }
        autoRow("Only on Wi-Fi", null, auto.wifiOnly) { auto.wifiOnly = it }
        autoRow("Only while charging", null, auto.chargingOnly) { auto.chargingOnly = it }

        section("Looking for new apps")
        val every = listOf(1, 7, 0)
        content.addView(Ui.Segments(this, listOf("Every day", "Every week", "When asked"), every.indexOf(store.repo.intervalDays).coerceAtLeast(0)) {
            store.repo.intervalDays = every[it]
        }.view, LinearLayout.LayoutParams(-1, -2).apply { setMargins(d(Ui.SIDE), d(Ui.SIDE), d(Ui.SIDE), d(4)) })
        row("Look now", null) { store.repo.refresh(force = true) }
        val wifi = switch(store.repo.wifiOnly, "Only on Wi-Fi") { store.repo.wifiOnly = it }
        row("Only on Wi-Fi", "On mobile data it waits; Look now still works", end = wifi) { wifi.toggle() }
        if (store.repo.busy) content.addView(note("Reading the repositories…"))
        store.repo.error?.let { content.addView(note(it)) }
    }

    private fun repoRow(r: Repo, i: Int, all: List<Repo>) {
        val n = store.repo.count(r.address)
        val err = store.repo.status[r.address].orEmpty()
        val sub = listOfNotNull(
            r.address.removePrefix("https://"),
            when { !r.enabled -> null; err.isNotEmpty() -> "Couldn't read it: $err"; n != null -> "$n apps"; else -> null },
        ).joinToString("\n")
        row(r.name.ifEmpty { r.address }, sub, end = switch(r.enabled, "On: " + r.name.ifEmpty { r.address }) { on ->
            Repos.save(this, all.map { if (it.address == r.address) it.copy(enabled = on) else it }); store.repo.reload()
        }) { open = if (open == r.address) null else r.address; build() }
        if (open != r.address) return
        // Its actions open under it, as the Store's buttons (a tap on the row again closes them).
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPadding(d(16), d(4), d(12), d(10))
        }
        fun action(label: String, red: Boolean = false, go: () -> Unit) = bar.addView(Ui.button(this, if (red) Ui.Kind.NEGATIVE else Ui.Kind.NEUTRAL).apply {
            text = label; contentDescription = label
            setOnClickListener { go(); build() }
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = d(8) })
        if (i > 0) action("Move up") { Repos.save(this, all.toMutableList().apply { add(i - 1, removeAt(i)) }); open = null; store.repo.reload() }
        if (r.address != Repos.FDROID) action("Remove", red = true) { Repos.save(this, all - r); open = null; store.repo.reload() }
        content.addView(bar)
        if (r.fingerprint.isNotEmpty()) content.addView(note("Signing key " + r.fingerprint.chunked(4).joinToString(" ")).apply {
            setTextIsSelectable(true)
        })
        content.addView(Ui.separator(this))
    }

    private fun githubRow(e: GithubSource.Entry) {
        val github = store.repo.github
        val status = github.status(e.repo)
        val sub = listOfNotNull(
            "github.com/" + e.repo,
            when {
                status == null -> "Not read yet"
                status.isNotEmpty() -> "Couldn't read it: $status"
                !github.hasApp(e.repo) -> "No release yet"
                else -> null
            },
            github.refused(e.repo).ifEmpty { null },
        ).joinToString("\n")
        val id = "github:" + e.repo
        row(e.etesian?.name ?: github.appName(e.repo) ?: e.repo, sub) { open = if (open == id) null else id; build() }
        if (open != id) return
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(d(16), d(4), d(12), d(10))
        }
        bar.addView(Ui.text(this, 14f, Ui.SECONDARY).apply { text = "Pre-releases too" }, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(switch(e.prereleases, "Pre-releases too: " + e.repo) { github.setPrereleases(e.repo, it); store.repo.reloadGithub() })
        if (e.etesian == null) bar.addView(Ui.button(this, Ui.Kind.NEGATIVE).apply {
            text = "Remove"; contentDescription = "Remove " + e.repo
            setOnClickListener { github.remove(e.repo); open = null; store.repo.reloadGithub(); build() }
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = d(12) })
        content.addView(bar)
        content.addView(Ui.separator(this))
    }

    private fun field(hint: String, uri: Boolean = true) = Ui.Field(this, hint).apply {
        input.inputType = InputType.TYPE_CLASS_TEXT or
            (if (uri) InputType.TYPE_TEXT_VARIATION_URI else InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }

    /** A one-field form in place of the row called [title]; [save] returns what is wrong, or null when it is done. */
    private fun form(title: String, hint: String, value: String, button: String, uri: Boolean, save: (String) -> String?) {
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(d(16), d(8), d(16), d(12)) }
        val input = field(hint, uri).apply { input.setText(value) }
        val msg = Ui.text(this, 13f, Ui.SECONDARY)
        val ok = Ui.button(this).apply {
            text = button; contentDescription = button
            setOnClickListener { save(input.input.text.toString())?.let { msg.text = it } ?: build() }
        }
        form.addView(input.view, LinearLayout.LayoutParams(-1, -2))
        form.addView(msg, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) })
        form.addView(ok, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.END; topMargin = d(8) })
        val at = (0 until content.childCount).firstOrNull { (content.getChildAt(it).contentDescription ?: "") == title } ?: return
        content.removeViewAt(at); content.addView(form, at)
        input.input.requestFocus()
    }

    private fun githubForm() = form(ADD_GITHUB, "owner/name, or its github.com address", "", "Add", uri = true) { typed ->
        val repo = GithubRules.repo(typed)
        when {
            repo == null -> "That isn't a GitHub repository: owner/name, or its address."
            !store.repo.github.add(repo) -> "It's already in the list."
            else -> { store.repo.reloadGithub(); null }
        }
    }

    private fun tokenForm() = form(TOKEN, "A personal access token (no permissions needed)", store.repo.github.token, "Save", uri = false) { typed ->
        store.repo.github.token = typed
        store.repo.reloadGithub()
        null
    }

    /** The form for a new repository, in place of its row. */
    private fun addForm() {
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(d(16), d(8), d(16), d(12)) }
        val address = field("Address, e.g. https://example.org/fdroid/repo")
        val fp = field("Fingerprint (optional)")
        val msg = Ui.text(this, 13f, Ui.SECONDARY)
        val add = Ui.button(this).apply {
            text = "Add"; contentDescription = "Add"
            setOnClickListener {
                val parsed = Repos.fromInput(address.input.text.toString(), fp.input.text.toString())
                val all = Repos.list(this@SettingsActivity)
                when {
                    parsed == null -> msg.text = "That isn't a repository address (or the fingerprint isn't 64 letters and digits)."
                    all.any { it.address == parsed.first } -> msg.text = "It's already in the list."
                    else -> {
                        val name = android.net.Uri.parse(parsed.first).host.orEmpty().removePrefix("www.")
                        Repos.save(this@SettingsActivity, all + Repo(parsed.first, parsed.second, name, true))
                        store.repo.reload(); build()
                    }
                }
            }
        }
        form.addView(address.view, LinearLayout.LayoutParams(-1, -2))
        form.addView(fp.view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(8) })
        form.addView(msg, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) })
        form.addView(add, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.END; topMargin = d(8) })
        // Replaces the "Add a repository" row.
        val at = (0 until content.childCount).firstOrNull { (content.getChildAt(it).contentDescription ?: "") == "Add a repository" } ?: return
        content.removeViewAt(at); content.addView(form, at)
        address.input.requestFocus()
    }

    private fun section(t: String) {
        // No line between the last row of a part and the next part's band.
        content.getChildAt(content.childCount - 1)?.takeIf { it.tag == RULE }?.let(content::removeView)
        content.addView(Ui.band(this, t))
    }

    private fun note(t: String) = Ui.text(this, 14f, Ui.SECONDARY).apply { text = t; setPadding(d(Ui.SIDE + 2), d(8), d(Ui.SIDE + 2), d(8)) }

    private fun switch(on: Boolean, label: String, set: (Boolean) -> Unit) = Ui.switch(this, on, label, set)

    private fun row(title: String, sub: String?, end: View? = null, tap: () -> Unit) {
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.row_bg); minimumHeight = d(58); setPadding(d(Ui.SIDE + 2), d(8), d(Ui.SIDE), d(8))
            contentDescription = title
            setOnClickListener { tap() }
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(this@SettingsActivity, 18f, face = Ui.bold).apply { text = title })
                if (!sub.isNullOrEmpty()) addView(Ui.text(this@SettingsActivity, 14f, Ui.SECONDARY).apply { text = sub })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            end?.let { addView(it, LinearLayout.LayoutParams(-2, -2).apply { marginStart = d(10) }) }
        })
        content.addView(Ui.separator(this).apply { tag = RULE })
    }
}
