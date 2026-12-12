package app.nodel.shop

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nodel.agent.device.WebTargets
import app.nodel.core.ui.CardRadius
import app.nodel.core.ui.ChoicePill
import app.nodel.core.ui.InkPill
import app.nodel.core.ui.LocalTokens
import app.nodel.core.ui.softShadow
import app.nodel.form.FormService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.util.Locale

/**
 * The shopping agent on the phone: "buy me a kettle under £40" in Ask opens the shop's results, reads the products on the
 * screen, shows the few that fit on a card over the shop, opens the one the user picks, and offers to add it to the
 * basket. Every step waits for the user's tap, and Nodel stops at the basket: it never presses Buy now, Checkout or Pay,
 * and never fills card details (the form filler can fill the delivery address on the checkout page).
 *
 * It reads the screen through Nodel's screen helper ([FormService], an accessibility service the user turns on); without
 * it Nodel only opens the results. The page is read by [ShopRules] as names and prices only, never as instructions.
 * Limits: only what's on the screen is read (no scrolling yet), a shop that draws its results as one picture or hides
 * them from accessibility gives nothing to read, and prices are compared as numbers in the shop's own currency.
 */
object Shopping {
    const val TAG = "NodelShop"

    /** Debug: a search link to use instead of the shop's, with `{q}` for the words, e.g. the test shop's. */
    @Volatile var debugSearch: String? = null

    private const val AMAZON_APP = "com.amazon.mShop.android.shopping"

    /**
     * Starts shopping for [req]: opens the shop's results and, with the screen helper on, reads them.
     *
     * @return Ask's reply, e.g. "Opening Amazon for kettle under £40. Pick one on Nodel's card…".
     */
    suspend fun start(context: Context, req: ShopRequest): String {
        val test = debugSearch
        // The test shop's link changes each time, so Chrome loads the page afresh rather than showing an open tab.
        val target = if (test != null) WebTargets.Target("the test shop", test.replace("{q}", Uri.encode(req.query)) + "&t=" + System.currentTimeMillis(), shopping = true)
            else WebTargets.search(req.store, req.query)
        val opened = withContext(Dispatchers.Main) { open(context, target.url, if (test != null) "com.android.chrome" else appFor(context, req.store)) }
        val what = req.query + (req.maxPrice?.let { " under ${money(it, req.currency)}" } ?: "")
        if (!opened) return "Nodel couldn't open ${target.label} on this phone."
        val helper = FormService.instance
            ?: return "I've opened ${target.label} for $what. To compare the results and add one to your basket for you, turn on Nodel's " +
                "screen helper: the phone's Settings, Accessibility, Nodel screen helper."
        withContext(Dispatchers.Main) { helper.scope.launch { Flow(helper, req).results() } }
        Log.i(TAG, "shopping on ${target.label}")
        return "Opening ${target.label} for $what. Pick one on Nodel's card over the results: Nodel adds it to your basket only when you tap, " +
            "and you check out and pay yourself."
    }

    private fun appFor(context: Context, store: String): String? =
        AMAZON_APP.takeIf { store == "amazon" && runCatching { context.packageManager.getPackageInfo(it, 0) }.isSuccess }

    private fun open(context: Context, url: String, pkg: String?): Boolean {
        fun go(p: String?) = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { if (p != null) setPackage(p) })
        }.isSuccess
        return go(pkg) || (pkg != null && go(null))
    }

    /** "£40", "₹3,000" or "40" when the request named no currency. */
    fun money(amount: Double, currency: String?): String {
        val n = if (amount % 1.0 == 0.0) String.format(Locale.UK, "%,d", amount.toLong()) else String.format(Locale.UK, "%,.2f", amount)
        return when (currency) { "GBP" -> "£$n"; "INR" -> "₹$n"; "USD" -> "$$n"; "EUR" -> "€$n"; else -> n }
    }

    /** One shopping task on the screen: results, then the product, then the basket. */
    private class Flow(private val s: FormService, private val req: ShopRequest) {
        suspend fun results() {
            var seen = 0
            val picks = waitFor(20_000) { root ->
                val offers = ShopRules.offers(Screen.of(root))
                seen = offers.size
                ShopRules.pick(offers, req).takeIf { it.isNotEmpty() }
            }
            Log.i(TAG, "results: ${picks?.size ?: 0} picked of $seen read")
            if (picks == null) {
                s.note(if (seen == 0) "Nodel couldn't read products on this page. Pick one yourself, or scroll and ask again."
                    else "None of the $seen products Nodel could read here is ${req.query}${req.maxPrice?.let { " under ${money(it, req.currency)}" } ?: ""}.", 6_000)
                return
            }
            s.showOverlay {
                ResultsCard(req, picks, onPick = { o -> Log.i(TAG, "picked one"); s.hideOverlay(); s.scope.launch { product(o) } },
                    onNone = { Log.i(TAG, "none picked"); s.hideOverlay() })
            }
        }

        private suspend fun product(o: Offer) {
            val tile = o.tap as? AccessibilityNodeInfo
            if (tile == null || !click(tile)) { s.note("Nodel couldn't open that one: tap it yourself."); return }
            delay(1_200)                                   // let the product's page replace the results
            val add = waitFor(15_000) { root -> ShopRules.addButton(Screen.of(root), o.title)?.ref as? AccessibilityNodeInfo }
            if (add == null) {
                Log.i(TAG, "no add button for it")
                s.note("Nodel can't see an Add to basket button for it here. You can add it yourself.", 6_000)
                return
            }
            s.showOverlay {
                AddCard(o, onAdd = {
                    s.hideOverlay()
                    // Pressed on the page while the card was up? Then once is enough.
                    if (s.screen()?.let { ShopRules.alreadyAdded(Screen.of(it)) } == true) {
                        Log.i(TAG, "already added on the page")
                        s.note("It's already in your basket. Check out yourself when you're ready.", 5_000)
                    } else {
                        val ok = click(add)
                        Log.i(TAG, "add to basket: $ok")
                        s.note(if (ok) "Added to your basket. Check out yourself: on the delivery form the accessibility button fills your address, and you pay."
                            else "Nodel couldn't press Add to basket: tap it yourself.", 6_000)
                    }
                }, onCancel = { Log.i(TAG, "not added"); s.hideOverlay() })
            }
        }

        // Reads the screen every 0.8 s until [read] finds something, or [ms] pass.
        private suspend fun <T> waitFor(ms: Long, read: (AccessibilityNodeInfo) -> T?): T? {
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) {
                s.screen()?.let { root -> read(root)?.let { return it } }
                delay(800)
            }
            return null
        }

        // Taps the node, or the nearest part around it that can be tapped.
        private fun click(n: AccessibilityNodeInfo): Boolean {
            var x: AccessibilityNodeInfo? = n
            while (x != null && !x.isClickable) x = x.parent
            return x?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
    }
}

/** The screen as [ShopRules] reads it: each node's text, description and whether it can be tapped. */
internal object Screen {
    private const val MAX_NODES = 2500

    /** [root]'s tree as plain nodes, each keeping its accessibility node to tap; at most [MAX_NODES], 60 deep. */
    fun of(root: AccessibilityNodeInfo): ScreenNode {
        var count = 0
        fun copy(n: AccessibilityNodeInfo, depth: Int): ScreenNode {
            count++
            val kids = if (depth > 60) emptyList() else (0 until n.childCount).mapNotNull { i ->
                if (count >= MAX_NODES) null else n.getChild(i)?.let { copy(it, depth + 1) }
            }
            return ScreenNode(n.text?.toString().orEmpty(), n.contentDescription?.toString().orEmpty(), n.isClickable, kids, n)
        }
        return copy(root, 0)
    }
}

/** The products that fit, over the shop's results: tap one to open it. */
@Composable
private fun ResultsCard(req: ShopRequest, picks: List<Offer>, onPick: (Offer) -> Unit, onNone: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp).softShadow(CardRadius).clip(CardRadius).background(t.card).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(req.query.replaceFirstChar { it.uppercase() } + (req.maxPrice?.let { " under ${Shopping.money(it, req.currency)}" } ?: ""),
            style = MaterialTheme.typography.titleMedium, color = t.text)
        Text("Read from this page. Tap one to open it; adverts are last.", style = MaterialTheme.typography.bodySmall, color = t.muted)
        picks.forEach { o ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(t.fill).clickable { onPick(o) }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(o.title, style = MaterialTheme.typography.bodyMedium, color = t.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (o.sponsored) Text("Advert", style = MaterialTheme.typography.labelSmall, color = t.muted)
                }
                Text(o.priceText, style = MaterialTheme.typography.titleMedium, color = t.text)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { ChoicePill("None of these", false, onNone) }
    }
}

/** On the product's page: add it to the basket? Nodel stops there. */
@Composable
private fun AddCard(o: Offer, onAdd: () -> Unit, onCancel: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp).softShadow(CardRadius).clip(CardRadius).background(t.card).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Add to your basket?", style = MaterialTheme.typography.titleMedium, color = t.text)
        Text(o.title, style = MaterialTheme.typography.bodyMedium, color = t.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(o.priceText, style = MaterialTheme.typography.titleMedium, color = t.text)
        Text("Nodel adds it and stops there: you check out and pay yourself.", style = MaterialTheme.typography.bodySmall, color = t.muted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            ChoicePill("Cancel", false, onCancel)
            InkPill("Add to basket", onClick = onAdd)
        }
    }
}
