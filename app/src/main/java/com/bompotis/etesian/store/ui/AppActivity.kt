package com.bompotis.etesian.store.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Html
import android.text.method.LinkMovementMethod
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.bompotis.etesian.store.ChangeBus
import com.bompotis.etesian.store.R
import com.bompotis.etesian.store.StoreApplication
import com.bompotis.etesian.store.data.FdroidApp
import com.bompotis.etesian.store.ui.Ui.oneLine
import java.text.DateFormat
import java.util.Date

/** An app's page: what it is, its button, its pictures, then About, Details and Permissions under their bands. */
class AppActivity : Activity() {
    companion object {
        private const val EXTRA_PKG = "pkg"

        fun start(ctx: Context, pkg: String) {
            ctx.startActivity(Intent(ctx, AppActivity::class.java).putExtra(EXTRA_PKG, pkg))
        }
    }

    private val store by lazy { StoreApplication.get(this) }
    private var pkg: String? = null
    private var shownApp: FdroidApp? = null
    private lateinit var content: LinearLayout
    private lateinit var header: Ui.Header
    private var actionButton: TextView? = null
    private var uninstallButton: TextView? = null

    private val listener: (Int) -> Unit = { kind ->
        if (kind == ChangeBus.INDEX) render() else updateButtons()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pkg = intent.getStringExtra(EXTRA_PKG)
            ?: intent.data?.getQueryParameter("id")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.PAGE)
        }
        header = Ui.Header(this, getString(R.string.app_name))
        root.addView(header.view)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(content)
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val toolbar = Ui.Toolbar(this, root)
        // The window's decor view exists only after setContentView.
        setContentView(root)
        Ui.setupWindow(this, root, header.view, toolbar, scroll)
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

    private fun d(v: Int) = Ui.dp(this, v)

    private fun render() {
        val p = pkg
        val app = p?.let { store.repo.index?.apps?.get(it) }
        if (app != null && app === shownApp) {
            updateButtons()
            return
        }
        shownApp = app
        content.removeAllViews()
        actionButton = null
        uninstallButton = null
        if (app == null) {
            if (!store.repo.busy) {
                content.addView(Ui.text(this, 16f, Ui.SECONDARY).apply {
                    setText(R.string.app_not_found)
                    setPadding(d(16), d(24), d(16), d(24))
                })
            }
            return
        }
        header.title.text = app.name
        buildTop(app)
        buildScreenshots(app)
        if (app.summary.isNotBlank() || app.description.isNotBlank()) {
            content.addView(Ui.band(this, getString(R.string.about)))
            if (app.summary.isNotBlank()) section(Ui.text(this, 16f, face = Ui.bold).apply { text = app.summary })
            if (app.description.isNotBlank()) section(Ui.text(this, 16f).apply {
                text = Html.fromHtml(app.description, Html.FROM_HTML_MODE_COMPACT).trim()
                movementMethod = LinkMovementMethod.getInstance()
                setLinkTextColor(Ui.LINK)
                setLineSpacing(0f, 1.15f)
            })
        }
        buildInfo(app)
        buildPermissions(app)
        updateButtons()
    }

    private fun section(view: View) {
        view.setPadding(d(Ui.SIDE + 2), d(10), d(Ui.SIDE + 2), d(12))
        content.addView(view)
    }

    private fun buildTop(app: FdroidApp) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(d(Ui.SIDE), d(14), d(Ui.SIDE), d(4))
        }
        val iconPx = d(84)
        val icon = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        Ui.squircle(icon)
        row.addView(icon, LinearLayout.LayoutParams(iconPx, iconPx))
        store.images.load(icon, app.icon?.let { app.file(it) }, iconPx, icon = true)

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun line(s: String?, face: android.graphics.Typeface = Ui.regular, color: Int = Ui.SECONDARY) {
            if (!s.isNullOrBlank()) col.addView(Ui.text(this, 16f, color, face).oneLine().apply { text = s })
        }
        line(app.author ?: app.name, Ui.bold, Ui.TEXT)
        line(store.repo.index?.categoryName(app))
        line(listOfNotNull(app.suggested.versionName.takeIf { it.isNotBlank() }, app.suggested.size.takeIf { it > 0 }?.let(Ui::formatSize)).joinToString(" · "))
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = d(14) })
        content.addView(row)

        val action = Ui.button(this).apply { setOnClickListener { AppActions.perform(this@AppActivity, app) } }
        val uninstall = Ui.button(this, Ui.Kind.NEUTRAL).apply {
            setText(R.string.action_uninstall)
            setOnClickListener { store.installer.uninstall(app.packageName, app.name) }
        }
        content.addView(LinearLayout(this).apply {
            setPadding(d(Ui.SIDE), d(10), d(Ui.SIDE), d(16))
            addView(action, LinearLayout.LayoutParams(0, -2, 1f))
            addView(uninstall, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = d(Ui.SIDE) })
        })
        actionButton = action
        uninstallButton = uninstall
    }

    private fun buildScreenshots(app: FdroidApp) {
        if (app.screenshots.isEmpty()) return
        content.addView(Ui.band(this, getString(R.string.screenshots)))
        val h = d(260)
        val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (s in app.screenshots) {
            val iv = ImageView(this).apply {
                adjustViewBounds = true
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            strip.addView(iv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, h).apply {
                marginEnd = d(8)
            })
            store.images.load(iv, app.file(s), h)
        }
        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(strip)
        }
        section(scroller)
    }

    private fun buildInfo(app: FdroidApp) {
        content.addView(Ui.band(this, getString(R.string.details)))
        val v = app.suggested
        val table = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun line(label: Int, value: String?) {
            if (value.isNullOrBlank()) return
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, d(3), 0, d(3))
            }
            r.addView(Ui.text(this, 15f, Ui.SECONDARY).apply { setText(label) },
                LinearLayout.LayoutParams(d(104), ViewGroup.LayoutParams.WRAP_CONTENT))
            r.addView(Ui.text(this, 15f).apply { text = value; setTextIsSelectable(true) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            table.addView(r)
        }
        // A release that wasn't read yet has only its tag: its number is known once it is fetched.
        line(R.string.info_version, if (v.versionCode > 0) "${v.versionName} (${v.versionCode})" else v.versionName)
        line(R.string.info_source, app.github?.let { "github.com/$it" })
        line(R.string.info_size, v.size.takeIf { it > 0 }?.let(Ui::formatSize))
        line(R.string.info_license, app.license)
        if (app.lastUpdated > 0) {
            line(R.string.info_updated, DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(app.lastUpdated)))
        }
        line(R.string.info_package, app.packageName)
        val info = AppActions.installedInfo(this, app.packageName)
        if (info != null && !AppActions.signerMatches(info, app)) {
            table.addView(Ui.text(this, 15f, Ui.RED).apply {
                setText(R.string.signer_mismatch)
                setPadding(0, d(8), 0, 0)
            })
        }
        section(table)
    }

    private fun buildPermissions(app: FdroidApp) {
        // Its release wasn't read yet, so they aren't known.
        if (app.github != null && app.suggested.versionName.isEmpty()) return
        content.addView(Ui.band(this, getString(R.string.permissions)))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val pm = packageManager
        val perms = app.suggested.permissions
        if (perms.isEmpty()) {
            col.addView(Ui.text(this, 15f, Ui.SECONDARY).apply { setText(R.string.no_permissions) })
        }
        for (p in perms) {
            val label = try {
                pm.getPermissionInfo(p, 0).loadLabel(pm).toString()
                    .replaceFirstChar { it.uppercase() }
            } catch (e: Exception) {
                null
            }
            col.addView(Ui.text(this, 15f).apply { text = label ?: p })
            if (label != null) col.addView(Ui.text(this, 13f, Ui.SECONDARY).apply { text = p })
        }
        section(col)
    }

    private fun updateButtons() {
        val app = shownApp ?: return
        actionButton?.let { AppActions.bind(it, app) }
        val installed = AppActions.installedInfo(this, app.packageName) != null
        uninstallButton?.visibility =
            if (installed && store.installer.state(app.packageName) == null) View.VISIBLE else View.GONE
    }
}
