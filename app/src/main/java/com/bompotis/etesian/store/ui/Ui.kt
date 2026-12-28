package com.bompotis.etesian.store.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import com.bompotis.etesian.store.R
import com.bompotis.etesian.toolbar.EtesianToolbar

/** The look of the N9's own Store: its colours (measured on its screens), rows, bands, buttons and toolbar. */
object Ui {
    const val PAGE = 0xFFF0F1F3.toInt()
    const val BAND = 0xFFE4E3E8.toInt()
    const val TEXT = 0xFF191919.toInt()
    const val SECONDARY = 0xFF505050.toInt()
    const val SEPARATOR = 0xFFD7D7D9.toInt()
    const val BLUE = 0xFF147BD7.toInt()
    const val LINK = 0xFF1C51AF.toInt()
    const val RED = 0xFFD42D2A.toInt()
    /** From a row's side to its icon, and from there to the text beside a 60dp icon. */
    const val SIDE = 12
    const val ICON = 60

    val regular: Typeface by lazy { Typeface.create("etesian-text", Typeface.NORMAL) }
    val light: Typeface by lazy { Typeface.create(regular, 300, false) }
    val bold: Typeface by lazy { Typeface.create(regular, Typeface.BOLD) }

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    /** [color] darker ([by] under 1) or lighter (over 1). */
    fun shade(color: Int, by: Float): Int {
        fun part(c: Int) = (if (by <= 1f) c * by else c + (255 - c) * (by - 1f)).toInt().coerceIn(0, 255)
        return Color.rgb(part(Color.red(color)), part(Color.green(color)), part(Color.blue(color)))
    }

    fun text(ctx: Context, sp: Float, color: Int = TEXT, face: Typeface = regular): TextView =
        TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(color)
            typeface = face
        }

    fun TextView.oneLine() = apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }

    fun separator(ctx: Context): View = View(ctx).apply {
        setBackgroundColor(SEPARATOR)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1)).apply {
            marginStart = dp(ctx, SIDE); marginEnd = dp(ctx, SIDE)
        }
    }

    /** The grey band that names a part of a page. */
    fun band(ctx: Context, title: String = ""): TextView = text(ctx, 15f, TEXT, bold).apply {
        text = title
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(ctx, 30)
        setPadding(dp(ctx, SIDE + 2), dp(ctx, 4), dp(ctx, SIDE), dp(ctx, 4))
        setBackgroundColor(BAND)
        if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    fun chevron(ctx: Context): ImageView = ImageView(ctx).apply {
        setImageResource(R.drawable.ic_chevron_right)
        imageTintList = ColorStateList.valueOf(TEXT)
        layoutParams = LinearLayout.LayoutParams(dp(ctx, 26), dp(ctx, 26))
    }

    /** Clips a view to the N9 squircle (largest centred square). */
    fun squircle(view: View) {
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                val side = minOf(v.width, v.height).toFloat()
                if (side > 0f) outline.setPath(Shapes.squircle(side, (v.width - side) / 2f, (v.height - side) / 2f))
            }
        }
        view.clipToOutline = true
    }

    enum class Kind { ACCENT, NEUTRAL, NEGATIVE }

    fun button(ctx: Context, kind: Kind = Kind.ACCENT): TextView = text(ctx, 16f, face = bold).apply {
        gravity = Gravity.CENTER
        minWidth = dp(ctx, 96)
        minHeight = dp(ctx, 44)
        setPadding(dp(ctx, 18), 0, dp(ctx, 18), 0)
        style(this, kind)
    }

    fun style(button: TextView, kind: Kind) {
        if (button.getTag(R.id.button_kind) == kind) return
        button.setTag(R.id.button_kind, kind)
        val base = when (kind) { Kind.ACCENT -> BLUE; Kind.NEUTRAL -> 0xFFF7F7F8.toInt(); Kind.NEGATIVE -> RED }
        button.setTextColor(if (kind == Kind.NEUTRAL) TEXT else Color.WHITE)
        button.background = Shapes.Face(shade(base, 1.12f), shade(base, 0.92f), shade(base, 0.76f), button.resources.displayMetrics.density)
    }

    /** A field as the N9's: white, with squircle ends and a cross that empties it. */
    class Field(ctx: Context, hint: String) {
        val input = EditText(ctx).apply {
            this.hint = hint
            contentDescription = hint
            setSingleLine()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = regular
            setTextColor(TEXT)
            setHintTextColor(0xFF6A6A6A.toInt())
            background = null
            setPadding(dp(ctx, 16), 0, dp(ctx, 46), 0)
        }
        private val clear = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_close)
            imageTintList = ColorStateList.valueOf(TEXT)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(ctx, 12), dp(ctx, 12), dp(ctx, 12), dp(ctx, 12))
            contentDescription = ctx.getString(R.string.clear)
            visibility = View.GONE
            setOnClickListener { input.setText("") }
        }
        val view = FrameLayout(ctx).apply {
            background = Shapes.Face(Color.WHITE, Color.WHITE, 0xFFB4B4B8.toInt(), resources.displayMetrics.density, stateful = false)
            addView(input, FrameLayout.LayoutParams(-1, dp(ctx, 46)))
            addView(clear, FrameLayout.LayoutParams(dp(ctx, 46), dp(ctx, 46), Gravity.END))
        }

        init { onChange {} }

        fun onChange(changed: (String) -> Unit) = input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                clear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                changed(s.toString())
            }
        })
    }

    /** One choice of a few, side by side, as over the Store's lists on the N9. */
    class Segments(ctx: Context, private val labels: List<String>, chosen: Int, private val choose: (Int) -> Unit) {
        private val density = ctx.resources.displayMetrics.density
        private val cells: List<TextView> = labels.mapIndexed { i, label ->
            text(ctx, 15f, TEXT, bold).apply {
                text = label
                gravity = Gravity.CENTER
                oneLine()
                setPadding(dp(ctx, 6), 0, dp(ctx, 6), 0)
                setOnClickListener { if (!isSelected) { select(i); choose(i) } }
            }
        }
        val view = LinearLayout(ctx).apply {
            background = Shapes.Face(Color.WHITE, 0xFFF3F3F4.toInt(), 0xFFC4C4C8.toInt(), density, stateful = false)
            setPadding(density.toInt(), density.toInt(), density.toInt(), density.toInt())
            cells.forEachIndexed { i, c ->
                if (i > 0) addView(View(ctx).apply { setBackgroundColor(SEPARATOR) }, LinearLayout.LayoutParams(density.toInt(), -1))
                addView(c, LinearLayout.LayoutParams(0, dp(ctx, 42), 1f))
            }
        }

        init { select(chosen) }

        fun select(chosen: Int): Unit = cells.forEachIndexed { i, c ->
            c.isSelected = i == chosen
            c.setTextColor(if (i == chosen) Color.WHITE else TEXT)
            c.background = if (i != chosen) null else Shapes.Face(shade(BLUE, 1.08f), BLUE,
                left = i == 0, right = i == labels.lastIndex, stateful = false)
        }
    }

    fun switch(ctx: Context, on: Boolean, label: String, set: (Boolean) -> Unit) = Switch(ctx).apply {
        val density = resources.displayMetrics.density
        thumbDrawable = Shapes.Switch(knob = true, density)
        trackDrawable = Shapes.Switch(knob = false, density)
        thumbTintList = null
        trackTintList = null
        background = null
        switchMinWidth = dp(ctx, 54)
        isChecked = on
        contentDescription = label
        setOnCheckedChangeListener { _, v -> set(v) }
    }

    /** The page's title in large light type over a hairline. */
    class Header(ctx: Context, titleText: String) {
        val title: TextView = text(ctx, 29f, TEXT, light).apply {
            text = titleText
            gravity = Gravity.CENTER_VERTICAL
            oneLine()
            if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        }
        val view = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(PAGE)
            addView(title, LinearLayout.LayoutParams(-1, dp(ctx, 62)).apply { marginStart = dp(ctx, SIDE + 2); marginEnd = dp(ctx, SIDE) })
            addView(View(ctx).apply { setBackgroundColor(SEPARATOR) }, LinearLayout.LayoutParams(-1, dp(ctx, 1)))
        }
    }

    private class Tab(val id: String, val icon: Int, val label: Int)

    /**
     * The toolbar of the N9's Store, the same on every page: Back, then the four views as plain links. On a view its
     * own link is lit and Back is greyed; on any other page ([chosen] -1) none is lit and Back works.
     * It is Etesian's own bar where the phone has it, else the same bar at the bottom of [root].
     */
    class Toolbar(
        private val activity: Activity, root: LinearLayout, chosen: Int = -1,
        private val choose: (Int) -> Unit = { MainActivity.open(activity, it) },
    ) {
        private val tabs = listOf(
            Tab("home", R.drawable.ic_home, R.string.tab_home),
            Tab("categories", R.drawable.ic_list, R.string.tab_categories),
            Tab("search", R.drawable.ic_search, R.string.tab_search),
            Tab("mine", R.drawable.ic_person, R.string.tab_mine),
        )
        private val own: LinearLayout? = if (EtesianToolbar.isAvailable(activity)) null else LinearLayout(activity).apply {
            background = EtesianToolbar.barBackground(activity, false)
            isClickable = true
        }
        /** Under the bar while Android's gesture line is there: left black, so the bar ends over the line. */
        private val line: View? = own?.let { View(activity).apply { setBackgroundColor(Color.BLACK) } }
        /** The height of the phone's own navigation buttons under the bar: the cells reach down through it. */
        private var below = 0

        init {
            own?.let { root.addView(it, LinearLayout.LayoutParams(-1, -2)) }
            line?.let { root.addView(it, LinearLayout.LayoutParams(-1, 0)) }
            select(chosen)
        }

        /**
         * Tells the bar how much of the phone's navigation is under it, and whether that is only the gesture line;
         * false when there is no bar of its own (Etesian's toolbar, which has the gestures to itself).
         */
        fun inset(all: Int, gestures: Boolean): Boolean {
            val bar = own ?: return false
            line!!.layoutParams = line.layoutParams.apply { height = if (gestures) all else 0 }
            below = if (gestures) 0 else all
            for (i in 0 until bar.childCount) bar.getChildAt(i).apply {
                setPadding(0, 0, 0, below)
                layoutParams = layoutParams.apply { height = dp(activity, 64) + below }
            }
            return true
        }

        fun select(chosen: Int) {
            val back = chosen < 0
            val picture = if (back) R.drawable.bar_back else R.drawable.bar_back_off
            if (own == null) {
                EtesianToolbar.of(activity).setStyle(EtesianToolbar.STYLE_LIGHT)
                    .setBack(true).setBackEnabled(back).setBackImage(picture)
                    .setItems(tabs.mapIndexed { i, t ->
                        // The pictures have the N9's shading, for the light bar.
                        EtesianToolbar.Item.tab(t.id, t.icon, activity.getString(t.label), i == chosen).setTinted(false)
                    }) { id -> tabs.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let(choose) }
                return
            }
            own.removeAllViews()
            // Measured on the N9 (337 px wide): 56 px for Back, 70 for each view.
            add(own, picture, 48, R.string.back, 0.8f).apply {
                isEnabled = back
                if (back) setOnClickListener { @Suppress("DEPRECATION") activity.onBackPressed() }
            }
            tabs.forEachIndexed { i, t ->
                add(own, t.icon, 30, t.label, 1f).apply {
                    isSelected = i == chosen
                    if (i == chosen) setBackgroundColor(0x66FFFFFF)
                    setOnClickListener { choose(i) }
                }
            }
        }

        private fun add(bar: LinearLayout, picture: Int, size: Int, label: Int, weight: Float): View {
            val image = ImageView(activity).apply { setImageResource(picture) }
            val cell = object : FrameLayout(activity) {
                override fun dispatchSetPressed(pressed: Boolean) {
                    super.dispatchSetPressed(pressed)
                    image.alpha = if (pressed) 0.6f else 1f
                }

                override fun getAccessibilityClassName(): CharSequence = android.widget.Button::class.java.name
            }
            cell.contentDescription = activity.getString(label)
            cell.setPadding(0, 0, 0, below)
            cell.addView(image, FrameLayout.LayoutParams(dp(activity, size), dp(activity, size), Gravity.CENTER))
            bar.addView(cell, LinearLayout.LayoutParams(0, dp(activity, 64) + below, weight))
            return cell
        }
    }

    /** Edge-to-edge: header grows under the status bar; the toolbar, or without its own bar the page's [list], over the navigation. */
    fun setupWindow(activity: Activity, root: View, header: View, toolbar: Toolbar, list: View) {
        activity.window.setDecorFitsSystemWindows(false)
        val lightTop = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
        val lightBottom = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        activity.window.insetsController?.setSystemBarsAppearance(lightTop or lightBottom, lightTop or lightBottom)
        val hTop = header.paddingTop
        val bBottom = list.paddingBottom
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            header.setPadding(header.paddingLeft, hTop + bars.top, header.paddingRight, header.paddingBottom)
            // Navigation buttons take taps; the gesture line does not.
            val gestures = insets.getInsets(WindowInsets.Type.navigationBars()).bottom > 0 &&
                insets.getInsets(WindowInsets.Type.tappableElement()).bottom == 0
            val own = toolbar.inset(bars.bottom, gestures)
            activity.window.insetsController?.setSystemBarsAppearance(if (own && gestures) 0 else lightBottom, lightBottom)
            if (!own) list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, bBottom + bars.bottom)
            root.setPadding(bars.left, 0, bars.right, 0)
            insets
        }
    }

    fun formatSize(bytes: Long): String = when {
        bytes <= 0 -> "–"
        bytes < 1024 * 1024 -> "%.0f kB".format(bytes / 1024.0)
        else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }
}
