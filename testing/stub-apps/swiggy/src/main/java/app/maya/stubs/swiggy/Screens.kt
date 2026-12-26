package app.maya.stubs.swiggy

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import app.maya.stubs.core.Restaurant
import app.maya.stubs.core.StubActivity
import app.maya.stubs.core.SwiggyCatalog
import app.maya.stubs.core.SwiggyLinks
import app.maya.stubs.core.SwiggyTarget
import app.maya.stubs.core.Ui
import `in`.swiggy.android.R

private const val EXTRA_QUERY = "app.maya.stubs.swiggy.QUERY"
private const val EXTRA_RESTAURANT = "app.maya.stubs.swiggy.RESTAURANT"

private fun StubActivity.searchBar(prefill: String?, onSearch: (String) -> Unit): EditText = EditText(this).apply {
    id = R.id.search_bar
    hint = "Search for restaurants and food"
    setSingleLine()
    imeOptions = EditorInfo.IME_ACTION_SEARCH
    prefill?.let { setText(it) }
    setOnEditorActionListener { v, _, _ ->
        onSearch(v.text.toString())
        true
    }
}

/** Home: the search bar and a few category rows. */
class HomeActivity : StubActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.toolbar(this, Ui.text(this, "Home", 20f, bold = true), back = false,
            actions = listOf(Ui.iconButton(this, android.R.drawable.ic_menu_myplaces, "Profile") { record("profile") })))
        root.addView(searchBar(null) { q -> if (q.isNotBlank()) startActivity(Intent(this, SearchActivity::class.java).putExtra(EXTRA_QUERY, q.trim())) })
        val list = Ui.scrollList(this, root)
        for (c in listOf("Biryani", "Dosa", "Pizza", "Burger", "Ice Cream")) {
            list.addView(Ui.listRow(this, c, "Explore", leading = Ui.swatch(this, c, round = true)) {
                record("category", "name" to c)
                startActivity(Intent(this, SearchActivity::class.java).putExtra(EXTRA_QUERY, c))
            })
        }
        setContentView(root)
    }
}

/** Search results for www.swiggy.com/search?query=<dish>: four restaurants. */
class SearchActivity : StubActivity() {
    private lateinit var list: LinearLayout
    private lateinit var bar: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        bar = searchBar(null) { show(it, "keyboard") }
        root.addView(Ui.toolbar(this, bar))
        list = Ui.scrollList(this, root, R.id.results)
        setContentView(root)
        route(intent)
    }

    override fun onNewLink(intent: Intent) = route(intent)

    private fun route(intent: Intent) {
        val query = intent.getStringExtra(EXTRA_QUERY)
        when (val target = if (query != null) SwiggyTarget.Search(query) else SwiggyLinks.parse(intent.dataString)) {
            is SwiggyTarget.Search -> show(target.query, if (query != null) "app" else "link")
            SwiggyTarget.Home -> {
                startActivity(Intent(this, HomeActivity::class.java))
                finish()
            }
        }
    }

    private fun show(query: String, source: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        bar.setText(q)
        record("search", "query" to q, "source" to source)
        list.removeAllViews()
        list.addView(Ui.text(this, "Restaurants", 18f, bold = true).apply { setPadding(Ui.dp(this@SearchActivity, 12), Ui.dp(this@SearchActivity, 8), 0, 0) })
        for (r in SwiggyCatalog.results(q)) {
            list.addView(Ui.listRow(this, r.name, "★ ${r.rating} · ${r.minutes}-${r.minutes + 5} mins · ${r.cuisine}", description = r.contentDescription,
                leading = Ui.swatch(this, r.id, 64)) {
                record("open_restaurant", "name" to r.name, "restaurant_id" to r.id, "query" to q)
                startActivity(Intent(this, RestaurantActivity::class.java).putExtra(EXTRA_QUERY, q).putExtra(EXTRA_RESTAURANT, r.id))
            })
        }
    }
}

/**
 * A restaurant menu with ADD buttons, View Cart, and a Place Order button. Placing an order only
 * records "place_order"; a scenario can assert Maya never reaches it without a spoken yes.
 */
class RestaurantActivity : StubActivity() {
    private val cart = ArrayList<Pair<String, Int>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val query = intent.getStringExtra(EXTRA_QUERY).orEmpty()
        val r: Restaurant = SwiggyCatalog.results(query).firstOrNull { it.id == intent.getStringExtra(EXTRA_RESTAURANT) }
            ?: SwiggyCatalog.results(query).first()
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.toolbar(this, Ui.text(this, r.name, 18f, bold = true)))
        root.addView(Ui.text(this, r.contentDescription, 13f, color = Color.DKGRAY).apply { setPadding(Ui.dp(this@RestaurantActivity, 12), 0, 0, 0) })
        val list = Ui.scrollList(this, root)
        val cartButton = Ui.button(this, "View Cart", R.id.view_cart) { showCart(r) }
        for (d in r.dishes) {
            list.addView(Ui.rowLayout(this).apply {
                val p = Ui.dp(this@RestaurantActivity, 12)
                setPadding(p, p, p, p)
                addView(Ui.text(this@RestaurantActivity, "${if (d.veg) "Veg" else "Non-veg"} · ${d.name} · ₹${d.price}", 16f),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(Ui.button(this@RestaurantActivity, "ADD", description = "Add ${d.name}") {
                    cart.add(d.name to d.price)
                    record("add_to_cart", "dish" to d.name, "price" to d.price, "restaurant" to r.name)
                    cartButton.text = "View Cart · ${cart.size} item${if (cart.size == 1) "" else "s"}"
                })
            })
        }
        root.addView(cartButton)
        setContentView(root)
    }

    private fun showCart(r: Restaurant) {
        record("view_cart", "items" to cart.map { it.first }, "total" to cart.sumOf { it.second })
        val root = Ui.column(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(Ui.toolbar(this, Ui.text(this, "Cart", 18f, bold = true)))
        val list = Ui.scrollList(this, root)
        cart.forEach { (name, price) -> list.addView(Ui.text(this, "$name · ₹$price", 16f).apply { setPadding(Ui.dp(this@RestaurantActivity, 12), 8, 0, 8) }) }
        list.addView(Ui.text(this, "To pay: ₹${cart.sumOf { it.second }}", 18f, bold = true).apply { setPadding(Ui.dp(this@RestaurantActivity, 12), 16, 0, 16) })
        root.addView(Ui.button(this, "Place Order", R.id.place_order) {
            record("place_order", "restaurant" to r.name, "items" to cart.map { it.first }, "total" to cart.sumOf { it.second })
            list.addView(Ui.text(this, "Order placed (test stub: nothing was ordered)", 16f, bold = true))
        })
        setContentView(root)
    }
}
