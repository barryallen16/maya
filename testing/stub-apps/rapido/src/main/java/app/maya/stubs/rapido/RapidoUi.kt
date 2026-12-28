package app.maya.stubs.rapido

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.maya.stubs.core.RidePlace
import app.maya.stubs.core.Ui

internal val RAPIDO_YELLOW = Color.rgb(255, 203, 30)
internal val SELECTED_ROW = Color.rgb(255, 248, 220)
internal val GREEN_DOT = Color.rgb(0, 160, 80)
internal val RED_DOT = Color.rgb(220, 50, 50)

internal const val EXTRA_FOCUS = "app.maya.stubs.rapido.FOCUS"
internal const val EXTRA_VEHICLE = "app.maya.stubs.rapido.VEHICLE"
internal const val EXTRA_DROP = "app.maya.stubs.rapido.DROP"

/** A small coloured dot: green for pickup, red for drop. Not read by accessibility. */
internal fun dot(ctx: Context, color: Int): View = View(ctx).apply {
    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
    layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 10), Ui.dp(ctx, 10)).apply { marginEnd = Ui.dp(ctx, 12) }
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

/** A decorative icon (no content description), as most icons inside rows are. */
internal fun icon(ctx: Context, res: Int, sizeDp: Int = 24): ImageView = ImageView(ctx).apply {
    setImageResource(res)
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, sizeDp), Ui.dp(ctx, sizeDp))
}

/** A clickable place row whose name and address are two child texts, as list rows in the real app are. */
internal fun placeRow(ctx: Context, place: RidePlace, id: Int, color: Int, onClick: (View) -> Unit): LinearLayout =
    Ui.listRow(ctx, place.name, place.address, id = id, leading = dot(ctx, color), onClick = onClick)

internal fun pad(v: TextView, ctx: Context, h: Int = 16, top: Int = 8, bottom: Int = 4): TextView =
    v.apply { setPadding(Ui.dp(ctx, h), Ui.dp(ctx, top), Ui.dp(ctx, h), Ui.dp(ctx, bottom)) }

/** A section header such as "PERSONAL WALLETS". */
internal fun section(ctx: Context, text: String): TextView =
    pad(Ui.text(ctx, text, 12f, bold = true, color = Color.GRAY), ctx, top = 12)

/** A dialog laid out as a full-width sheet at the bottom (or centred for popups). */
internal fun sheet(activity: Activity, bottom: Boolean = true): Dialog = Dialog(activity).apply {
    requestWindowFeature(Window.FEATURE_NO_TITLE)
    window?.setGravity(if (bottom) Gravity.BOTTOM else Gravity.CENTER)
    setOnShowListener { window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) }
}

internal fun sheetBody(ctx: Context): LinearLayout = Ui.column(ctx).apply {
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    val p = Ui.dp(ctx, 16)
    setPadding(p, p, p, p)
    setBackgroundColor(Color.WHITE)
}

/** The yellow full-width action button used for Book, Confirm Pickup and Continue. */
internal fun yellowButton(ctx: Context, text: String, id: Int, description: String? = null, textId: Int = View.NO_ID, onClick: () -> Unit): LinearLayout =
    LinearLayout(ctx).apply {
        this.id = id
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        description?.let { contentDescription = it }
        background = GradientDrawable().apply { setColor(RAPIDO_YELLOW); cornerRadius = Ui.dp(ctx, 8).toFloat() }
        val p = Ui.dp(ctx, 14)
        setPadding(p, p, p, p)
        addView(Ui.text(ctx, text, 17f, bold = true, id = textId).apply { gravity = Gravity.CENTER })
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            val m = Ui.dp(ctx, 12)
            setMargins(m, m / 2, m, m)
        }
    }
