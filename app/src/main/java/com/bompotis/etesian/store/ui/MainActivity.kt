package com.bompotis.etesian.store.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bompotis.etesian.store.ChangeBus
import com.bompotis.etesian.store.R
import com.bompotis.etesian.store.StoreApplication
import com.bompotis.etesian.store.data.FdroidApp
import com.bompotis.etesian.store.data.RepoIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.bompotis.etesian.fastscroll.EtesianFastScroller

/** The four views of the N9's Store, switched from its toolbar: home, categories, search and My stuff. */
class MainActivity : Activity() {
    companion object {
        private const val TAB_HOME = 0
        private const val TAB_CATEGORIES = 1
        private const val TAB_SEARCH = 2
        private const val TAB_MINE = 3
        private const val KEY_TAB = "tab"

        /** One of the four views, from any other page: that page and the ones under it are left. */
        fun open(from: Activity, tab: Int) {
            from.startActivity(Intent(from, MainActivity::class.java).putExtra(KEY_TAB, tab))
            // Opened from outside (a market link), it isn't over the Store's main page, which would not close it.
            from.finish()
            @Suppress("DEPRECATION") from.overridePendingTransition(0, 0)
        }
    }

    private val scope = MainScope()
    private val app by lazy { StoreApplication.get(this) }
    private lateinit var adapter: AppAdapter
    private lateinit var status: TextView
    private lateinit var search: Ui.Field
    private lateinit var header: Ui.Header
    private lateinit var toolbar: Ui.Toolbar
    private lateinit var list: RecyclerView
    private var scroller: EtesianFastScroller? = null
    private var tab = TAB_HOME
    private var shownIndex: RepoIndex? = null
    private var shownTab = -1
    private var shownNote: String? = null
    private var searchJob: Job? = null
    private var updatesJob: Job? = null

    private val listener: (Int) -> Unit = { kind ->
        when (kind) {
            ChangeBus.INDEX -> render(force = false)
            ChangeBus.PACKAGES -> {
                if (tab == TAB_MINE) loadUpdates() else adapter.notifyDataSetChanged()
            }
            else -> adapter.notifyDataSetChanged()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tab = savedInstanceState?.getInt(KEY_TAB, TAB_HOME) ?: intent.getIntExtra(KEY_TAB, TAB_HOME)
        if (app.debuggable) intent.getStringExtra("github_base")?.let { base ->
            // Tests only: a GitHub API of their own (TestHook); "" takes it away again.
            getSharedPreferences("debug", MODE_PRIVATE).edit().putString("github_base", base).apply()
            com.bompotis.etesian.store.data.github.TestHook.githubBase = base.ifEmpty { null }
            app.repo.reloadGithub()
        }
        val d = { v: Int -> Ui.dp(this, v) }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.PAGE)
        }
        header = Ui.Header(this, getString(R.string.app_name))
        // Search has its field where the other views have their title, as on the N9.
        search = Ui.Field(this, getString(R.string.search_hint)).apply {
            input.imeOptions = EditorInfo.IME_ACTION_SEARCH
            onChange { runSearch(debounce = true) }
        }
        header.view.addView(search.view, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(d(Ui.SIDE), d(8), d(Ui.SIDE), d(8))
        })
        root.addView(header.view)

        status = Ui.text(this, 14f, Ui.SECONDARY).apply {
            setPadding(d(Ui.SIDE + 2), d(8), d(Ui.SIDE), d(8))
            visibility = View.GONE
        }
        root.addView(status)

        adapter = AppAdapter(this)
        list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = this@MainActivity.adapter
            itemAnimator = null
        }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        toolbar = Ui.Toolbar(this, root, tab, ::selectTab)

        // The window's decor view exists only after setContentView.
        setContentView(root)
        Ui.setupWindow(this, root, header.view, toolbar, list)
        list.clipToPadding = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val to = intent.getIntExtra(KEY_TAB, -1)
        if (to < 0) return
        list.scrollToPosition(0)
        selectTab(to)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_TAB, tab)
    }

    override fun onStart() {
        super.onStart()
        ChangeBus.add(listener)
        render(force = true)
    }

    override fun onStop() {
        ChangeBus.remove(listener)
        super.onStop()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun selectTab(i: Int) {
        if (i == tab) return
        tab = i
        val imm = getSystemService(InputMethodManager::class.java)
        if (i == TAB_SEARCH) {
            search.view.visibility = View.VISIBLE
            search.input.requestFocus()
            imm?.showSoftInput(search.input, 0)
        } else {
            imm?.hideSoftInputFromWindow(search.input.windowToken, 0)
        }
        render(force = true)
    }

    private fun render(force: Boolean) {
        val repo = app.repo
        val idx = repo.index
        val err = repo.error
        // What went wrong is said where the catalogue is: at home, and in My stuff where it can be read again.
        val said = when {
            repo.busy -> getString(R.string.updating)
            idx != null && tab != TAB_HOME && tab != TAB_MINE -> null
            err != null -> getString(R.string.update_failed, err)
            idx == null -> getString(R.string.no_catalogue)
            else -> null
        }
        // At home it is under the banner, which stays where it is.
        val note = said.takeIf { tab == TAB_HOME }
        status.text = said
        status.visibility = if (said == null || note != null) View.GONE else View.VISIBLE
        toolbar.select(tab)
        search.view.visibility = if (tab == TAB_SEARCH) View.VISIBLE else View.GONE
        header.title.visibility = if (tab == TAB_SEARCH) View.GONE else View.VISIBLE
        header.title.setText(when (tab) {
            TAB_CATEGORIES -> R.string.tab_categories
            TAB_MINE -> R.string.tab_mine
            else -> R.string.app_name
        })

        if (!force && idx === shownIndex && tab == shownTab && note == shownNote) {
            adapter.notifyDataSetChanged()
            return
        }
        val tabChanged = tab != shownTab
        shownIndex = idx
        shownTab = tab
        shownNote = note
        val top = listOfNotNull(Item.Banner(getString(R.string.welcome)), note?.let { Item.Note(it) })
        if (idx == null) {
            // Settings are there also before the first catalogue.
            adapter.items = when (tab) {
                TAB_HOME -> top
                TAB_MINE -> links()
                else -> emptyList()
            }
            return
        }
        fun row(a: FdroidApp) = Item.App(a, idx.categoryName(a))
        when (tab) {
            TAB_HOME -> adapter.items = buildList<Item> {
                addAll(top)
                if (idx.etesian.isNotEmpty()) {
                    add(Item.Section(getString(R.string.section_featured)))
                    idx.etesian.forEach { add(row(it)) }
                }
                if (idx.fromGithub.isNotEmpty()) {
                    add(Item.Section(getString(R.string.section_github)))
                    idx.fromGithub.forEach { add(row(it)) }
                }
                val newest = idx.byAdded.asSequence().filter { it.github == null }.take(10).toList()
                if (newest.isNotEmpty()) {
                    add(Item.Section(getString(R.string.section_new)))
                    newest.forEach { add(row(it)) }
                    add(Item.Section(getString(R.string.section_updated)))
                    idx.byUpdated.asSequence().filter { it.github == null }.take(40).forEach { add(row(it)) }
                }
            }
            TAB_CATEGORIES -> adapter.items = idx.categories.map {
                Item.Category(it.id, it.name, idx.categoryFaces[it.id])
            }
            TAB_SEARCH -> runSearch(debounce = false)
            TAB_MINE -> loadUpdates()
        }
        if (tabChanged) {
            list.scrollToPosition(0)
            updateScroller()
        }
    }

    // Letter jump only on the list sorted by name.
    private fun updateScroller() {
        val want = tab == TAB_CATEGORIES
        if (want == (scroller != null)) return
        scroller?.detach()
        // attach() adds a scroll listener that detach() leaves behind; the list has no others.
        list.clearOnScrollListeners()
        scroller = if (want) EtesianFastScroller.attach(list) { adapter.sectionFor(it) } else null
    }

    private fun runSearch(debounce: Boolean) {
        val idx = app.repo.index ?: return
        val q = search.input.text.toString()
        searchJob?.cancel()
        searchJob = scope.launch {
            if (debounce) delay(250)
            val results = withContext(Dispatchers.Default) { idx.search(q) }
            if (tab != TAB_SEARCH) return@launch
            adapter.items = when {
                q.isBlank() -> emptyList()
                results.isEmpty() -> listOf(Item.Note(getString(R.string.no_results)))
                else -> listOf(Item.Note(resources.getQuantityString(R.plurals.results, results.size, results.size), strong = true)) +
                    results.take(200).map { Item.App(it, idx.categoryName(it)) }
            }
        }
    }

    private fun loadUpdates() {
        val idx = app.repo.index ?: return
        updatesJob?.cancel()
        updatesJob = scope.launch {
            val found = withContext(Dispatchers.IO) { findUpdates(idx) }
            if (tab != TAB_MINE) return@launch
            adapter.items = buildList<Item> {
                add(Item.Section(getString(R.string.section_updates)))
                if (found.isEmpty()) add(Item.Note(getString(R.string.no_updates)))
                found.forEach { add(Item.App(it, idx.categoryName(it))) }
                if (found.size > 1) add(Item.Button(getString(R.string.update_all)) {
                    if (AppActions.allowedToInstall(this@MainActivity)) found.forEach { app.installer.install(it) }
                })
                addAll(links())
            }
        }
    }

    /** What is under the updates in My stuff. */
    private fun links(): List<Item> = buildList {
        val idx = app.repo.index
        add(Item.Section(getString(R.string.app_name)))
        if (idx != null) add(Item.Link(getString(R.string.installed_apps)) { CategoryActivity.installed(this@MainActivity) })
        add(Item.Link(getString(R.string.settings)) { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) })
        val read = app.repo.lastRead.takeIf { it > 0 }?.let {
            getString(R.string.catalogue_from, if (System.currentTimeMillis() - it < DateUtils.MINUTE_IN_MILLIS) getString(R.string.just_now)
            else DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS))
        }
        add(Item.Link(getString(R.string.refresh_catalogue), read, leads = false) { app.repo.refresh(force = true) })
    }

    private fun findUpdates(idx: RepoIndex): List<FdroidApp> = AppActions.updates(this, idx)
}
