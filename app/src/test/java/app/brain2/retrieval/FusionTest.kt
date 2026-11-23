package app.brain2.retrieval

import app.brain2.retrieval.Fusion.Ranked
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Task 11.5: RRF math, time filter, recency, exclusions-by-construction. */
class FusionTest {
    private fun f(id: Long) = SourceRef(SourceRef.Kind.FACT, id)
    private val w = RankerWeights(vector = 1.0, lexical = 1.0, graph = 1.2, tauDays = 120.0, k = 60)

    @Test fun rrfSumsWeightedReciprocalRanks() {
        val out = Fusion.rrf(mapOf(
            Fusion.VECTOR to listOf(Ranked(f(1)), Ranked(f(2))),
            Fusion.LEXICAL to listOf(Ranked(f(2)), Ranked(f(3))),
        ), w)
        val s = out.associate { it.ref to it.score }
        assertEquals(1.0 / 61, s.getValue(f(1)), 1e-12)
        assertEquals(1.0 / 62 + 1.0 / 61, s.getValue(f(2)), 1e-12)
        assertEquals(f(2), out.first().ref)   // agreement across signals wins
        assertEquals(mapOf(Fusion.VECTOR to 2, Fusion.LEXICAL to 1), out.first().ranks)
    }

    @Test fun graphWeightAndDepthBoostApply() {
        val out = Fusion.rrf(mapOf(Fusion.GRAPH to listOf(Ranked(f(1), Fusion.depthBoost(0)), Ranked(f(2), Fusion.depthBoost(2)))), w)
        val s = out.associate { it.ref to it.score }
        assertEquals(1.2 / 61, s.getValue(f(1)), 1e-12)
        assertEquals(1.2 * 0.5 / 62, s.getValue(f(2)), 1e-12)
    }

    @Test fun recencyDecaysAndTimeFilterReplacesIt() {
        val today = LocalDate.of(2026, 11, 22)
        assertEquals(1.0, Fusion.recency(today, today, 120.0), 1e-9)
        assertEquals(Math.exp(-1.0), Fusion.recency(today.minusDays(120), today, 120.0), 1e-9)
        assertEquals(1.0, Fusion.recency(null, today, 120.0), 1e-9)

        val dates = mapOf(f(1) to LocalDate.of(2026, 9, 10), f(2) to LocalDate.of(2026, 11, 20), f(3) to null)
        val fused = Fusion.rrf(mapOf(Fusion.VECTOR to listOf(Ranked(f(1)), Ranked(f(2)), Ranked(f(3)))), w)
        // No filter: the recent item overtakes the older higher-ranked one.
        val decayed = Fusion.finalize(fused, { dates[it] }, today, w).map { it.ref }
        assertTrue(decayed.indexOf(f(2)) < decayed.indexOf(f(1)))
        // September filter: only f1 survives (undated items are excluded when a range is asked for), no decay.
        val sept = Fusion.finalize(fused, { dates[it] }, today, w, LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30))
        assertEquals(listOf(f(1)), sept.map { it.ref })
        assertEquals(1.0 / 61, sept.single().score, 1e-12)
    }

    @Test fun lexicalKeywordsAndScoring() {
        assertEquals(listOf("leeds", "job"), Lexical.keywords("Why did I turn down the Leeds job?").filter { it != "turn" && it != "down" })
        assertEquals("leeds* OR job*", Lexical.ftsMatch(listOf("leeds", "job")))
        assertTrue(Lexical.score("Declined the Leeds role because of the commute", listOf("leeds", "commute"), null) == 2.0)
        assertTrue(Lexical.score("the Leeds deck", listOf("leeds", "deck"), "leeds deck") > 2.0)
    }
}
