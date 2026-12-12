package app.nodel.shop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ShopRulesTest {
    @Test fun shoppingRequestsAreRead() {
        assertEquals(ShopRequest("kettle", 40.0, "GBP"), ShopRules.parse("Buy me a kettle under £40"))
        assertEquals(ShopRequest("AA batteries"), ShopRules.parse("Order AA batteries on Amazon."))
        assertEquals(ShopRequest("running shoes", 3000.0, "INR"), ShopRules.parse("Can you buy me running shoes for under 3000 rupees?"))
        assertEquals(ShopRequest("desk lamp", 25.0, "GBP", "ebay"), ShopRules.parse("Shop for a desk lamp £25 or less on eBay"))
        assertEquals(ShopRequest("phone charger"), ShopRules.parse("Add a phone charger to my basket"))
        assertEquals(ShopRequest("kettle"), ShopRules.parse("Buy a kettle online"))
        assertEquals(ShopRequest("two packs of printer paper", 15.0, "GBP"), ShopRules.parse("Please purchase two packs of printer paper, max £15"))
    }

    @Test fun otherMessagesAreNotShopping() {
        for (s in listOf("Buy milk", "Remind me to buy milk on the way home.", "What did I buy at Waitrose?", "Order a taxi",
                "Order my notes by date", "I bought a kettle yesterday", "Did I order the books?", "Add a note: call Tom",
                "Find me a café near me", "Order pizza for dinner")) {
            assertNull(s, ShopRules.parse(s))
        }
    }

    // No request in Maya's test sets (questions, routing, voice, actions) is taken for shopping.
    @Test fun noOtherAgentsRequestIsTaken() {
        val said = Regex("\"(?:text|question|q|request|said|heard)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
        val taken = File("../testdata/maya").listFiles { f -> f.name.endsWith(".jsonl") }!!.flatMap { f ->
            f.readLines().flatMap { line -> said.findAll(line).map { it.groupValues[1] }.toList() }
        }.filter { it.length < 200 && ShopRules.parse(it) != null }
        assertEquals(emptyList<String>(), taken)
    }

    private fun tile(vararg texts: String, clickable: Boolean = true) =
        ScreenNode(clickable = clickable, children = texts.map { ScreenNode(text = it) })

    private val results = ScreenNode(children = listOf(
        ScreenNode(text = "Results"),
        tile("Sponsored", "Russell Hobbs Electric Kettle 1.7L, Brushed Steel", "4.5 out of 5 stars", "£29.99"),
        tile("Kettle Descaler for Kettles and Coffee Machines, 6 Pack", "£7.49"),
        tile("Breville Flow Electric Kettle, 3kW Fast Boil", "RRP: £49.99", "£34", "99"),
        tile("Smeg Retro Style Electric Kettle, Cream", "£139.00"),
        tile("Tower Glass Electric Kettle with Blue LED", "Amazon's Choice", "£24.99"),
    ))

    @Test fun productsAreReadFromAResultsPage() {
        val offers = ShopRules.offers(results)
        assertEquals(5, offers.size)
        assertEquals("Breville Flow Electric Kettle, 3kW Fast Boil", offers[2].title)
        assertEquals(34.99, offers[2].price, 0.001)          // the split price, not the RRP
        assertTrue(offers[0].sponsored)
        assertEquals(1299.0, ShopRules.price("₹1,299 M.R.P: ₹2,499")!!.first, 0.001)
        assertEquals(29.99, ShopRules.price("Was £49.99 now £29.99")!!.first, 0.001)
    }

    @Test fun theRightOnesArePicked() {
        val picks = ShopRules.pick(ShopRules.offers(results), ShopRequest("kettle", 40.0, "GBP"))
        // Within £40, a kettle (not the descaler), adverts last, then cheapest first.
        assertEquals(listOf("Tower Glass Electric Kettle with Blue LED", "Breville Flow Electric Kettle, 3kW Fast Boil",
            "Russell Hobbs Electric Kettle 1.7L, Brushed Steel"), picks.map { it.title })
        assertEquals(emptyList<Offer>(), ShopRules.pick(ShopRules.offers(results), ShopRequest("toaster")))
    }

    @Test fun onlyAddToBasketIsPressedNeverBuyOrPay() {
        val page = ScreenNode(children = listOf(ScreenNode(text = "Buy Now", clickable = true), ScreenNode(text = "Add to Basket", clickable = true)))
        assertEquals("Add to Basket", ShopRules.addButton(page)!!.text)
        assertNull(ShopRules.addButton(ScreenNode(children = listOf(ScreenNode(text = "Buy Now", clickable = true)))))
        for (s in listOf("Buy Now", "Proceed to checkout", "Place your order", "Pay now", "Buy with 1-Click")) assertTrue(s, ShopRules.neverPress(s))
    }

    @Test fun aProductAlreadyAddedIsNotAddedAgain() {
        assertTrue(ShopRules.alreadyAdded(ScreenNode(children = listOf(ScreenNode(text = "Breville Flow Electric Kettle"), ScreenNode(text = "Added to basket")))))
        assertTrue(ShopRules.alreadyAdded(ScreenNode(children = listOf(ScreenNode(text = "Added to Cart")))))
        assertTrue(!ShopRules.alreadyAdded(ScreenNode(children = listOf(ScreenNode(text = "Not in basket"), ScreenNode(text = "Add to Basket", clickable = true)))))
        assertTrue(!ShopRules.alreadyAdded(ScreenNode(children = listOf(ScreenNode(text = "Added sugar: 0g")))))
    }

    @Test fun onAResultsPageOnlyTheChosenProductsButtonCounts() {
        fun tileWithButton(title: String, price: String) = ScreenNode(clickable = true, children = listOf(
            ScreenNode(text = title), ScreenNode(text = price), ScreenNode(text = "Add to cart", clickable = true, ref = title)))
        val page = ScreenNode(children = listOf(tileWithButton("Tower Glass Electric Kettle with Blue LED", "£24.99"),
            tileWithButton("Breville Flow Electric Kettle, 3kW Fast Boil", "£34.99")))
        assertEquals("Breville Flow Electric Kettle, 3kW Fast Boil", ShopRules.addButton(page, "Breville Flow Electric Kettle, 3kW Fast Boil")!!.ref)
        assertNull(ShopRules.addButton(page, "Smeg Retro Style Electric Kettle, Cream"))
        // A product's own page: one button outside any tile, and the name on the page.
        val own = ScreenNode(children = listOf(ScreenNode(text = "Breville Flow Electric Kettle, 3kW Fast Boil"), ScreenNode(text = "Add to Basket", clickable = true)))
        assertEquals("Add to Basket", ShopRules.addButton(own, "Breville Flow Electric Kettle, 3kW Fast Boil")!!.text)
        assertNull(ShopRules.addButton(own, "Smeg Retro Style Electric Kettle, Cream"))
    }
}
