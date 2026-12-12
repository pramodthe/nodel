package app.nodel.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebRulesTest {
    @Test fun searchesAskedForInSoManyWords() {
        assertEquals("the best budget 3D printer", WebRules.explicit("Search the web for the best budget 3D printer"))
        assertEquals("Brighton tide times", WebRules.explicit("Google Brighton tide times."))
        assertEquals("the Brighton Marathon date", WebRules.explicit("Look up the Brighton Marathon date online"))
        assertEquals("AirPods Pro price", WebRules.explicit("Can you search online for AirPods Pro price?"))
        assertNull(WebRules.explicit("Who is Priya?"))
        assertNull(WebRules.explicit("Search my notes for the dentist"))
        assertNull(WebRules.explicit("Look up Priya's number"))
    }

    @Test fun theLinkIsGooglesInEnglish() {
        assertEquals("https://www.google.com/search?q=will+it+rain+in+Brighton&hl=en", WebRules.searchUrl("will it rain in Brighton"))
    }

    @Test fun thePageKeepsTheResultsNotTheBrowser() {
        val page = WebRules.pageText(listOf("Search Google or type URL", "weather brighton", "All", "Images", "News",
            "Brighton, UK", "12°C", "Light rain · Wind: 19 km/h", "BBC Weather", "www.bbc.co.uk › weather › 2654710",
            "Brighton - BBC Weather", "12°C", "People also ask", "Feedback"), "weather brighton")
        assertEquals("Brighton, UK\n12°C\nLight rain · Wind: 19 km/h\nBBC Weather\nwww.bbc.co.uk › weather › 2654710\nBrighton - BBC Weather", page)
        assertEquals(listOf("bbc.co.uk"), WebRules.sites(page))
        assertTrue(WebRules.pageText(List(400) { "result line number $it with some words" }, "x").length <= WebRules.MAX_CHARS)
    }

    @Test fun anAnswerKeepsToThePagesNumbers() {
        val page = "Brighton, UK\n12°C\nLight rain\nPrice £1,299.00"
        assertTrue(WebRules.keepsToPage("It's 12°C with light rain in Brighton.", page))
        assertTrue(WebRules.keepsToPage("It costs £1299.00.", page))
        assertFalse(WebRules.keepsToPage("It's 14°C in Brighton.", page))
        assertTrue(WebRules.keepsToPage("Light rain in Brighton.", page))
    }
}
