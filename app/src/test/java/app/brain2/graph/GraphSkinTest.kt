package app.brain2.graph

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Brain2's stylesheet for the graph viewer page. */
class GraphSkinTest {
    private val page = "<html><head><style>.chip{}</style></head><body></body></html>"

    @Test fun theStylesheetGoesLastInTheHeadOnce() {
        val skinned = GraphSkin.apply(page)
        assertTrue(skinned.indexOf("brain2-skin") in skinned.indexOf(".chip{}")..skinned.indexOf("</head>"))
        assertEquals(skinned, GraphSkin.apply(skinned))
    }

    @Test fun itUsesBrain2sColours() {
        val css = GraphSkin.css()
        assertTrue(css, "--bg: #F2F3F5" in css && "--ink: #16181D" in css && "--you: #2F5BEA" in css)
    }

    @Test fun aPageWithoutAHeadIsLeftAlone() {
        assertEquals("<p>x</p>", GraphSkin.apply("<p>x</p>"))
    }

    @Test fun theFiltersButtonIsAddedAtTheEndOfTheBodyOnce() {
        val skinned = GraphSkin.apply(page)
        assertEquals(1, Regex("brain2-filters-open").findAll(skinned.substringAfter("<body>")).count())
        assertTrue(skinned.indexOf("<script>") > skinned.indexOf("<body>"))
    }
}
