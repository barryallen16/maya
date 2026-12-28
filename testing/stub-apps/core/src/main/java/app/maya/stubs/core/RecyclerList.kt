package app.maya.stubs.core

import android.content.Context
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.TextView

/**
 * A virtualised list that reports itself to accessibility as a RecyclerView, as list screens in
 * the real apps do. Only rows on screen exist in the accessibility tree; lower rows appear after
 * a scroll (ACTION_SCROLL_FORWARD or a swipe). Rows are built from the current state each time
 * they are shown, so they handle their own clicks and need no recycling.
 */
class RecyclerList(context: Context) : ListView(context) {
    private val rows = ArrayList<() -> View>()
    private val rowAdapter = object : BaseAdapter() {
        override fun getCount(): Int = rows.size
        override fun getItem(position: Int): Any = position
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View = rows[position]()
    }

    init {
        adapter = rowAdapter
        divider = null
        itemsCanFocus = true
        isVerticalScrollBarEnabled = true
    }

    override fun getAccessibilityClassName(): CharSequence = "androidx.recyclerview.widget.RecyclerView"

    fun setRows(builders: List<() -> View>) {
        rows.clear()
        rows.addAll(builders)
        rowAdapter.notifyDataSetChanged()
    }

    /** Rebuilds the visible rows from the current state (after a selection changes). */
    fun refresh() = rowAdapter.notifyDataSetChanged()
}

/** A struck-through price, as apps show the fare before a discount. */
fun TextView.struck(): TextView = apply { paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG }
