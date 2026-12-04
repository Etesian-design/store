package com.bompotis.etesian.store.ui

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.bompotis.etesian.store.ChangeBus
import com.bompotis.etesian.store.R
import com.bompotis.etesian.store.StoreApplication
import com.bompotis.etesian.store.data.Repo
import com.bompotis.etesian.store.data.Repos

/**
 * The Store's settings, in its own look (owner 2026-12-04: what F-Droid's client offers). The repositories, in
 * priority order, each on or off, with its address and how many apps it gave; a tap moves one up or removes it. Adding
 * one takes its address and, if known, its fingerprint (a shared repository link carries both). Then when to look
 * for new apps on its own, and whether only on Wi-Fi.
 */
class SettingsActivity : Activity() {
    private lateinit var content: LinearLayout
    private val store get() = StoreApplication.get(this)
    /** The repository whose actions are open. */
    private var open: String? = null
    private val listener: (Int) -> Unit = { if (it == ChangeBus.INDEX) build() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.WINDOW) }
        val header = Ui.Header(this, getString(R.string.settings))
        header.action(getString(R.string.refresh)) { store.repo.refresh(force = true) }
        root.addView(header.view)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, Ui.dp(this@SettingsActivity, 24)) }
        val scroll = ScrollView(this).apply { addView(content); clipToPadding = false }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        Ui.setupWindow(this, root, header.view, scroll)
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

        section("Looking for new apps")
        val days = store.repo.intervalDays
        listOf(1 to "Every day", 7 to "Every week", 0 to "Only when I tap Refresh").forEach { (n, label) ->
            row(label, null, end = if (n == days) tick() else null) { store.repo.intervalDays = n; build() }
        }
        row("Only on Wi-Fi", "On mobile data it waits; Refresh still works", end = switch(store.repo.wifiOnly, "Only on Wi-Fi") {
            store.repo.wifiOnly = it
        }) {}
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
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setBackgroundColor(Ui.LIST); setPadding(d(16), d(4), d(12), d(10))
        }
        fun action(label: String, red: Boolean = false, go: () -> Unit) = bar.addView(Ui.button(this).apply {
            text = label; contentDescription = label
            setBackgroundResource(if (red) R.drawable.btn_red else R.drawable.btn_grey)
            setOnClickListener { go(); build() }
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = d(8) })
        if (i > 0) action("Move up") { Repos.save(this, all.toMutableList().apply { add(i - 1, removeAt(i)) }); open = null; store.repo.reload() }
        if (r.address != Repos.FDROID) action("Remove", red = true) { Repos.save(this, all - r); open = null; store.repo.reload() }
        content.addView(bar)
        if (r.fingerprint.isNotEmpty()) content.addView(note("Signing key " + r.fingerprint.chunked(4).joinToString(" ")).apply {
            setBackgroundColor(Ui.LIST); setTextIsSelectable(true)
        })
        content.addView(Ui.separator(this))
    }

    /** The form for a new repository, in place of its row. */
    private fun addForm() {
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(d(16), d(8), d(16), d(12)); setBackgroundColor(Ui.LIST) }
        fun field(hint: String) = EditText(this).apply {
            this.hint = hint; setSingleLine(); setTextColor(Ui.TEXT); setHintTextColor(Ui.SECONDARY)
            setBackgroundResource(R.drawable.search_bg); setPadding(d(12), d(10), d(12), d(10))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; contentDescription = hint
        }
        val address = field("Address, e.g. https://example.org/fdroid/repo")
        val fp = field("Fingerprint (optional)")
        val msg = Ui.text(this, 13f, Ui.SECONDARY)
        val add = Ui.button(this).apply {
            text = "Add"; contentDescription = "Add"
            setOnClickListener {
                val parsed = Repos.fromInput(address.text.toString(), fp.text.toString())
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
        form.addView(address, LinearLayout.LayoutParams(-1, -2))
        form.addView(fp, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(8) })
        form.addView(msg, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) })
        form.addView(add, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.END; topMargin = d(8) })
        // Replaces the "Add a repository" row.
        val at = (0 until content.childCount).firstOrNull { (content.getChildAt(it).contentDescription ?: "") == "Add a repository" } ?: return
        content.removeViewAt(at); content.addView(form, at)
        address.requestFocus()
    }

    private fun section(t: String) = content.addView(Ui.text(this, 14f, Ui.BLUE).apply {
        text = t; setPadding(d(16), d(18), d(16), d(6))
    })

    private fun note(t: String) = Ui.text(this, 13f, Ui.SECONDARY).apply { text = t; setPadding(d(16), d(8), d(16), d(8)) }

    private fun tick() = Ui.text(this, 20f, Ui.BLUE).apply { text = "✓"; contentDescription = "Chosen" }

    private fun switch(on: Boolean, label: String, set: (Boolean) -> Unit) = Switch(this).apply {
        isChecked = on; contentDescription = label; setOnCheckedChangeListener { _, v -> set(v) }
    }

    private fun row(title: String, sub: String?, end: View? = null, tap: () -> Unit) {
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.row_bg); minimumHeight = d(60); setPadding(d(16), d(8), d(16), d(8))
            contentDescription = title
            setOnClickListener { tap() }
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(this@SettingsActivity, 17f).apply { text = title })
                if (!sub.isNullOrEmpty()) addView(Ui.text(this@SettingsActivity, 13f, Ui.SECONDARY).apply { text = sub })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            end?.let { addView(it) }
        })
        content.addView(Ui.separator(this))
    }
}
