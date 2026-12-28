package app.maya.stubs.core

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Small builders for code-only screens. Views that Maya or a test looks up get resource ids from
 * the app module (`res/values/ids.xml`), so the accessibility tree reports them as
 * `<package>:id/<name>`, the same as the real app. Icon buttons carry only a content
 * description, never text, because Maya's screen reader prefers text over the description.
 */
object Ui {
    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).roundToInt()

    fun column(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    fun rowLayout(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    /** A scrolling list container; add rows to the returned inner column. */
    fun scrollList(ctx: Context, parent: LinearLayout, id: Int = View.NO_ID): LinearLayout {
        val inner = column(ctx).apply { layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) }
        val scroll = ScrollView(ctx).apply {
            if (id != View.NO_ID) this.id = id
            isFillViewport = true
            addView(inner)
        }
        parent.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return inner
    }

    fun text(ctx: Context, value: CharSequence, sizeSp: Float = 16f, bold: Boolean = false, color: Int = Color.BLACK, id: Int = View.NO_ID): TextView =
        TextView(ctx).apply {
            if (id != View.NO_ID) this.id = id
            text = value
            textSize = sizeSp
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    /**
     * A borderless icon button: framework drawable, content description, no text. A null
     * [description] leaves it unlabeled, as some buttons in the real apps are.
     */
    fun iconButton(ctx: Context, icon: Int, description: String?, id: Int = View.NO_ID, onClick: (View) -> Unit): ImageButton =
        ImageButton(ctx).apply {
            if (id != View.NO_ID) this.id = id
            setImageResource(icon)
            contentDescription = description
            background = null
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            val p = dp(ctx, 10)
            setPadding(p, p, p, p)
            setOnClickListener(onClick)
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48))
        }

    fun button(ctx: Context, label: String, id: Int = View.NO_ID, description: String? = null, onClick: (View) -> Unit): Button =
        Button(ctx).apply {
            if (id != View.NO_ID) this.id = id
            text = label
            isAllCaps = false
            description?.let { contentDescription = it }
            setOnClickListener(onClick)
        }

    /** The theme's "up" arrow drawable. */
    fun backIcon(activity: Activity): Int {
        val attrs = activity.obtainStyledAttributes(intArrayOf(android.R.attr.homeAsUpIndicator))
        val icon = attrs.getResourceId(0, android.R.drawable.ic_menu_revert)
        attrs.recycle()
        return icon
    }

    /** The theme's "up" arrow, labelled "Navigate up" like every Material toolbar. */
    fun backButton(activity: Activity, onClick: (View) -> Unit = { activity.onBackPressed() }): ImageButton =
        iconButton(activity, backIcon(activity), "Navigate up", onClick = onClick)

    /** A toolbar row: optional back arrow, a title area that takes the free space, then actions. */
    fun toolbar(activity: Activity, title: View?, back: Boolean = true, color: Int = Color.WHITE, actions: List<View> = emptyList()): LinearLayout =
        rowLayout(activity).apply {
            setBackgroundColor(color)
            val p = dp(activity, 4)
            setPadding(p, p, p, p)
            if (back) addView(backButton(activity))
            if (title != null) addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            else addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
            actions.forEach { addView(it) }
        }

    /**
     * A clickable list row with a title and subtitle. When [description] is given, the row is one
     * accessibility node with that label and its texts are hidden, as list items in the real apps are.
     */
    fun listRow(
        ctx: Context,
        title: String,
        subtitle: String?,
        description: String? = null,
        id: Int = View.NO_ID,
        leading: View? = null,
        titleId: Int = View.NO_ID,
        onClick: (View) -> Unit,
    ): LinearLayout = rowLayout(ctx).apply {
        if (id != View.NO_ID) this.id = id
        val p = dp(ctx, 12)
        setPadding(p, p, p, p)
        isClickable = true
        isFocusable = true
        background = ctx.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)).let { a ->
            a.getDrawable(0).also { a.recycle() }
        }
        leading?.let { addView(it) }
        val texts = column(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(ctx, 12), 0, 0, 0)
            addView(text(ctx, title, 16f, bold = true, id = titleId).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
            subtitle?.let { addView(text(ctx, it, 13f, color = Color.DKGRAY).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }) }
        }
        addView(texts)
        if (description != null) {
            contentDescription = description
            texts.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            leading?.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        setOnClickListener(onClick)
    }

    /** A coloured square standing in for a thumbnail, avatar or album art. */
    fun swatch(ctx: Context, seed: String, sizeDp: Int = 48, round: Boolean = false): View = View(ctx).apply {
        val hue = (seed.hashCode() and 0x7fffffff) % 360
        background = GradientDrawable().apply {
            setColor(Color.HSVToColor(floatArrayOf(hue.toFloat(), 0.45f, 0.85f)))
            if (round) shape = GradientDrawable.OVAL else cornerRadius = dp(ctx, 6).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun divider(ctx: Context): View = View(ctx).apply {
        setBackgroundColor(Color.LTGRAY)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
    }
}
