package com.bompotis.etesian.store.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bompotis.etesian.store.ChangeBus
import com.bompotis.etesian.store.R
import com.bompotis.etesian.store.StoreApplication
import com.bompotis.etesian.store.data.FdroidApp
import com.bompotis.etesian.store.data.RepoIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.bompotis.etesian.fastscroll.EtesianFastScroller

/** The apps of one category, by the segments over them: new, updated, or A–Z (with the letters). Or the installed ones, A–Z. */
class CategoryActivity : Activity() {
    companion object {
        private const val EXTRA_ID = "id"
        private const val EXTRA_NAME = "name"
        private const val KEY_SORT = "sort"
        private const val NEW = 0
        private const val UPDATED = 1
        private const val BY_NAME = 2

        /** The apps on the phone that a catalogue has. */
        fun installed(ctx: Context) {
            ctx.startActivity(Intent(ctx, CategoryActivity::class.java))
        }

        fun start(ctx: Context, id: String, name: String) {
            ctx.startActivity(Intent(ctx, CategoryActivity::class.java)
                .putExtra(EXTRA_ID, id).putExtra(EXTRA_NAME, name))
        }
    }

    private val adapter by lazy { AppAdapter(this) }
    private var shown: RepoIndex? = null
    private var sort = UPDATED
    private lateinit var list: RecyclerView
    private var category: String? = null
    private val scope = MainScope()
    private var scroller: EtesianFastScroller? = null
    private val listener: (Int) -> Unit = { kind ->
        if (kind == ChangeBus.INDEX) render() else adapter.notifyDataSetChanged()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        category = intent.getStringExtra(EXTRA_ID)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.PAGE)
        }
        sort = if (category == null) BY_NAME else savedInstanceState?.getInt(KEY_SORT) ?: UPDATED
        val header = Ui.Header(this, intent.getStringExtra(EXTRA_NAME) ?: category ?: getString(R.string.installed_apps))
        root.addView(header.view)
        if (category != null) {
            val labels = listOf(R.string.sort_new, R.string.sort_updated, R.string.sort_name).map(::getString)
            root.addView(Ui.Segments(this, labels, sort) {
                sort = it
                shown = null
                render()
                list.scrollToPosition(0)
            }.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                val m = Ui.dp(this@CategoryActivity, Ui.SIDE)
                setMargins(m, m, m, m)
            })
        }
        list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@CategoryActivity)
            adapter = this@CategoryActivity.adapter
            itemAnimator = null
            clipToPadding = false
        }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val toolbar = Ui.Toolbar(this, root)
        // The window's decor view exists only after setContentView.
        setContentView(root)
        Ui.setupWindow(this, root, header.view, toolbar, list)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_SORT, sort)
    }

    override fun onStart() {
        super.onStart()
        ChangeBus.add(listener)
        render()
    }

    override fun onStop() {
        ChangeBus.remove(listener)
        super.onStop()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun render() {
        val byName = sort == BY_NAME
        if (byName != (scroller != null)) {
            scroller?.detach()
            // attach() adds a scroll listener that detach() leaves behind; the list has no others.
            list.clearOnScrollListeners()
            scroller = if (byName) EtesianFastScroller.attach(list) { adapter.sectionFor(it) } else null
        }
        val idx = StoreApplication.get(this).repo.index
        if (idx === shown) {
            adapter.notifyDataSetChanged()
            return
        }
        shown = idx
        val id = category
        if (idx == null) {
            adapter.items = emptyList()
            return
        }
        fun show(apps: List<FdroidApp>) { adapter.items = apps.map { Item.App(it, idx.categoryName(it)) } }
        if (id != null) {
            val apps = idx.inCategory(id)
            show(when (sort) { NEW -> apps.sortedByDescending { it.added }; BY_NAME -> apps.sortedBy { it.name.lowercase() }; else -> apps })
            return
        }
        scope.launch {
            val here = withContext(Dispatchers.IO) { packageManager.getInstalledPackages(0).mapNotNull { idx.apps[it.packageName] } }
            show(here.sortedBy { it.name.lowercase() })
        }
    }
}
