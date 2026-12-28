package com.bompotis.etesian.store.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bompotis.etesian.store.R
import com.bompotis.etesian.store.StoreApplication
import com.bompotis.etesian.store.data.FdroidApp
import com.bompotis.etesian.store.ui.Ui.oneLine

sealed class Item {
    /** The picture over the home view, with its line of text. */
    class Banner(val text: String) : Item()
    class Section(val title: String) : Item()
    class App(val app: FdroidApp, val category: String?) : Item()
    class Category(val id: String, val name: String, val face: FdroidApp?) : Item()
    class Note(val text: String, val strong: Boolean = false) : Item()
    /** A plain row that leads on to a page ([leads]) or does something. */
    class Link(val title: String, val detail: String? = null, val leads: Boolean = true, val go: () -> Unit) : Item()
    class Button(val label: String, val go: () -> Unit) : Item()
}

/** The lists of the N9's Store: bands, app rows of a big icon and three lines, categories, plain rows. */
class AppAdapter(private val activity: Activity) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    var items: List<Item> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    private val images = StoreApplication.get(activity).images
    private val iconPx = Ui.dp(activity, Ui.ICON)

    override fun getItemCount() = items.size

    /** First letter of an app / category row for the fast scroller ("#" for non-letters). */
    fun sectionFor(position: Int): String? {
        val name = when (val item = items.getOrNull(position)) {
            is Item.App -> item.app.name
            is Item.Category -> item.name
            else -> return null
        }
        val c = name.trimStart().firstOrNull()?.uppercaseChar() ?: return null
        return if (c.isLetter()) c.toString() else "#"
    }

    override fun getItemViewType(position: Int) = when (items[position]) {
        is Item.Section -> 0
        is Item.App -> 1
        is Item.Category -> 2
        is Item.Note -> 3
        is Item.Link -> 4
        is Item.Button -> 5
        is Item.Banner -> 6
    }

    /** One of the kinds of row; it only has the views its kind uses. */
    private class Holder(
        view: View, val title: TextView, val second: TextView? = null, val third: TextView? = null,
        val icon: ImageView? = null, val note: TextView? = null, val end: View? = null, val rule: View? = null,
    ) : RecyclerView.ViewHolder(view)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val ctx = parent.context
        val d = { v: Int -> Ui.dp(ctx, v) }
        return when (viewType) {
            0 -> Ui.band(ctx).let { full(it); Holder(it, it) }
            1 -> appRow(ctx, d)
            2 -> {
                val row = row(ctx, d, 72)
                val icon = icon(ctx, row)
                val title = Ui.text(ctx, 18f, face = Ui.bold).oneLine()
                row.addView(title, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = d(14) })
                row.addView(Ui.chevron(ctx))
                Holder(row, title, icon = icon)
            }
            3 -> Ui.text(ctx, 15f).let {
                it.setPadding(d(Ui.SIDE + 2), d(14), d(Ui.SIDE), d(10))
                full(it)
                Holder(it, it)
            }
            4 -> {
                val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                full(col)
                val rule = Ui.separator(ctx)
                val row = row(ctx, d, 56)
                val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(d(2), d(6), d(8), d(6)) }
                val title = Ui.text(ctx, 18f, face = Ui.bold)
                val detail = Ui.text(ctx, 14f, Ui.SECONDARY)
                texts.addView(title)
                texts.addView(detail)
                row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
                val chevron = Ui.chevron(ctx)
                row.addView(chevron)
                col.addView(rule)
                col.addView(row, LinearLayout.LayoutParams(-1, -2))
                Holder(col, title, second = detail, end = chevron, rule = rule)
            }
            6 -> {
                val caption = Ui.text(ctx, 20f, Color.WHITE, Ui.light).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minHeight = d(44)
                    setPadding(d(Ui.SIDE + 2), d(6), d(Ui.SIDE), d(6))
                    setBackgroundColor(0xD0050D1E.toInt())
                }
                val box = FrameLayout(ctx).apply {
                    background = BannerPicture(BitmapFactory.decodeResource(ctx.resources, R.drawable.banner_home), ctx.resources.displayMetrics.density)
                    // Under the logo and the bag, however tall large text makes the line.
                    setPadding(0, d(140), 0, 0)
                    addView(caption, FrameLayout.LayoutParams(-1, -2))
                }
                full(box)
                Holder(box, caption)
            }
            else -> {
                val button = Ui.button(ctx)
                val box = FrameLayout(ctx).apply { setPadding(d(Ui.SIDE), d(8), d(Ui.SIDE), d(16)); addView(button, FrameLayout.LayoutParams(-1, -2)) }
                full(box)
                Holder(box, button)
            }
        }
    }

    private fun appRow(ctx: Context, d: (Int) -> Int): Holder {
        val row = row(ctx, d, 81)
        val icon = icon(ctx, row)
        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val name = Ui.text(ctx, 18f, face = Ui.bold).oneLine()
        val category = Ui.text(ctx, 15f, Ui.SECONDARY).oneLine()
        val note = Ui.text(ctx, 14f, Ui.SECONDARY).oneLine()
        val summary = Ui.text(ctx, 14f, Ui.SECONDARY).oneLine()
        texts.addView(name)
        // As on the N9: the state is level with the second line, so the name has the whole width.
        texts.addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(category, LinearLayout.LayoutParams(0, -2, 1f))
            addView(note, LinearLayout.LayoutParams(-2, -2).apply { marginStart = d(8) })
        })
        texts.addView(summary)
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = d(14) })
        return Holder(row, name, second = category, third = summary, icon = icon, note = note)
    }

    private fun row(ctx: Context, d: (Int) -> Int, height: Int) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = d(height)
        setPadding(d(Ui.SIDE), d(5), d(Ui.SIDE), d(5))
        setBackgroundResource(R.drawable.row_bg)
        full(this)
    }

    private fun icon(ctx: Context, row: LinearLayout) = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        Ui.squircle(this)
        row.addView(this, LinearLayout.LayoutParams(iconPx, iconPx))
    }

    private fun full(v: View) {
        v.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun TextView.show(s: String?) {
        text = s.orEmpty()
        visibility = if (s.isNullOrBlank()) View.GONE else View.VISIBLE
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        holder as Holder
        when (val item = items[position]) {
            is Item.Section -> holder.title.text = item.title
            is Item.Banner -> holder.title.text = item.text
            is Item.Note -> {
                holder.title.text = item.text
                holder.title.typeface = if (item.strong) Ui.bold else Ui.regular
                holder.title.setTextColor(if (item.strong) Ui.TEXT else Ui.SECONDARY)
            }
            is Item.Category -> {
                holder.title.text = item.name
                images.load(holder.icon!!, item.face?.let { a -> a.icon?.let { a.file(it) } }, iconPx, icon = true)
                holder.itemView.setOnClickListener { CategoryActivity.start(activity, item.id, item.name) }
            }
            is Item.Link -> {
                holder.title.text = item.title
                holder.second!!.show(item.detail)
                holder.end!!.visibility = if (item.leads) View.VISIBLE else View.GONE
                holder.rule!!.visibility = if (items.getOrNull(position - 1) is Item.Link) View.VISIBLE else View.INVISIBLE
                holder.itemView.setOnClickListener { item.go() }
            }
            is Item.Button -> {
                holder.title.text = item.label
                holder.title.setOnClickListener { item.go() }
            }
            is Item.App -> {
                val app = item.app
                holder.title.text = app.name
                // INVISIBLE, not GONE: the state sits at the end of this line.
                holder.second!!.text = item.category ?: app.author.orEmpty()
                holder.third!!.show(app.summary)
                val note = AppActions.note(activity, app)
                holder.note!!.show(note?.first)
                note?.let { holder.note.setTextColor(it.second) }
                images.load(holder.icon!!, app.icon?.let { app.file(it) }, iconPx, icon = true)
                holder.itemView.setOnClickListener { AppActivity.start(activity, app.packageName) }
            }
        }
    }
}

/**
 * The banner, centred: the Etesian logo, the small squircles and the bag are in its middle and always whole. A page
 * narrower than them gets it smaller; one wider than the picture has its plain edges drawn on.
 */
private class BannerPicture(private val picture: Bitmap, private val density: Float) : Drawable() {
    private companion object {
        const val HEIGHT = 184f
        /** The width of what is in the middle, with a little room at its sides. */
        const val NEEDED = 392f
        const val FOOT = 0xFF0B2F78.toInt()
    }

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    override fun draw(canvas: Canvas) {
        val height = HEIGHT * density * minOf(1f, bounds.width() / (NEEDED * density))
        val width = height * picture.width / picture.height
        val left = bounds.exactCenterX() - width / 2
        val right = left + width
        val top = bounds.top.toFloat()
        canvas.save()
        canvas.clipRect(bounds)
        canvas.drawColor(FOOT)
        if (left > bounds.left) {
            canvas.drawBitmap(picture, Rect(0, 0, 1, picture.height), RectF(bounds.left.toFloat(), top, left + 1, top + height), paint)
            canvas.drawBitmap(picture, Rect(picture.width - 1, 0, picture.width, picture.height), RectF(right - 1, top, bounds.right.toFloat(), top + height), paint)
        }
        canvas.drawBitmap(picture, null, RectF(left, top, right, top + height), paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE
}
