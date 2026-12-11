package app.nodel.history

import app.nodel.history.HistoryRules.Ask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** Which time questions [HistoryRules] takes, and its replies, on Maya's notes (development questions only). */
class HistoryRulesTest {
    private val today = LocalDate.of(2026, 12, 11)
    private fun d(m: Int, day: Int) = LocalDate.of(2026, m, day)

    @Test fun whatEachQuestionAsks() {
        assertEquals(Ask.First("Daniel", met = true), HistoryRules.parse("When did I meet Daniel?", today))
        assertEquals(Ask.First("Gemma", met = false), HistoryRules.parse("When did I first write about Gemma?", today))
        assertEquals(Ask.First("Rosa", met = false), HistoryRules.parse("When did Rosa first come up in my notes?", today))
        assertEquals(Ask.First("Priya", met = false), HistoryRules.parse("Since when has Priya been in my notes?", today))
        assertEquals(Ask.First("Rosa's husband", met = true), HistoryRules.parse("When did I meet Rosa's husband?", today))
        assertEquals(Ask.Last("Sam", saw = false), HistoryRules.parse("When did I last mention Sam?", today))
        assertEquals(Ask.Last("Daniel", saw = true), HistoryRules.parse("When did I last see Daniel?", today))
        assertEquals(Ask.NewPeople(d(10, 1), d(10, 31), "October"), HistoryRules.parse("Who did I meet in October?", today))
        assertEquals(Ask.NewPeople(d(5, 1), d(5, 31), "May"), HistoryRules.parse("Who came up in my notes for the first time in May?", today))
        assertEquals(Ask.Story("Halcyon"), HistoryRules.parse("What happened with Halcyon over time?", today))
        assertEquals(Ask.Story("Leeds job offer"), HistoryRules.parse("What's the history of the Leeds job offer?", today))
        assertEquals(Ask.Story("Kemp Town flat"), HistoryRules.parse("How did the Kemp Town flat go, from start to finish?", today))
        assertEquals(Ask.Before("Rosa", d(11, 1), "November"), HistoryRules.parse("What did I know about Rosa before November?", today))
        assertEquals(Ask.Event("Tom", "leave", "Northlight"), HistoryRules.parse("When did Tom leave Northlight?", today))
        assertEquals(Ask.Event(null, "start", "Northlight"), HistoryRules.parse("When did I start working at Northlight?", today))
        assertEquals(Ask.Event(null, "decide", "Leeds relocation"), HistoryRules.parse("When did I decide about the Leeds relocation?", today))
        assertEquals(Ask.Event(null, "change my mind", "Kemp Town flat"), HistoryRules.parse("When did I change my mind about the Kemp Town flat?", today))
        assertEquals(Ask.Staff("Halcyon", "contact", d(6, 1), d(6, 30), "June"), HistoryRules.parse("Who was my contact at Halcyon in June?", today))
        assertEquals(Ask.Period(d(10, 12), d(10, 18), "the week of Mon 12 Oct"), HistoryRules.parse("What happened in the week of 12 October?", today))
        assertEquals(Ask.Period(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), "January 2026"), HistoryRules.parse("What did I write about in January 2026?", today))
        // Not these: a payment, a month's notes about one thing, a plain question.
        assertNull(HistoryRules.parse("When did I pay Priya back for the concert?", today))
        assertNull(HistoryRules.parse("What happened with Halcyon in September?", today))
        assertNull(HistoryRules.parse("Who is Daniel?", today))
        assertNull(HistoryRules.parse("When did I write about it?", today))  // "write about" without "first"
    }

    @Test fun aMonthIsTheLatestNotAfterToday() {
        assertEquals(Triple(d(12, 1), d(12, 31), "December"), HistoryRules.period("December", today))
        assertEquals(Triple(d(1, 1), d(1, 31), "January"), HistoryRules.period("January", today))
        assertEquals("March 2025", HistoryRules.period("March 2025", today)!!.third)
    }

    @Test fun theSentenceThatNamesThem() {
        assertEquals("Called Daniel about the flat like I said I would. His sister is called Rosa.",
            HistoryRules.sentence("Called Daniel about the flat like I said I would. His sister is called Rosa. The Kemp Town flat is £1,150 a month.", listOf("Rosa")))
        assertEquals("daniel's gig last night was brilliant he was doing sound for a folk band",
            HistoryRules.sentence("daniel's gig last night was brilliant he was doing sound for a folk band", listOf("Daniel")))
        assertNull(HistoryRules.sentence("Coffee with Priya.", listOf("Daniel")))
        // A whole word only: "Sam" isn't in "same".
        assertNull(HistoryRules.sentence("The same again.", listOf("Sam")))
        // Whatever a title's dots and initials: "Dr. Okafor" is Dr Okafor.
        assertEquals("Neurologist appointment with Dr. Okafor.", HistoryRules.sentence("Neurologist appointment with Dr. Okafor. She increased the evening dose.", listOf("Dr Okafor")))
    }

    @Test fun replies() {
        val notes = listOf(HistoryRules.Mention(d(10, 12), "Coffee at the Bond Street café with Priya. Her friend Daniel joined us — he's a sound engineer, really funny."),
            HistoryRules.Mention(d(11, 21), "daniel's gig last night was brilliant"))
        assertEquals("Your notes first mention Daniel on Mon 12 Oct: “Coffee at the Bond Street café with Priya. Her friend Daniel joined us — he's a sound engineer, really funny.”",
            HistoryRules.first("Daniel", notes.first(), listOf("Daniel"), today))
        assertEquals("Your notes last mention Daniel on Sat 21 Nov: “daniel's gig last night was brilliant”",
            HistoryRules.last("Daniel", notes.last(), listOf("Daniel"), today))
        assertEquals("Your notes don't mention Rosa's husband.", HistoryRules.first("Rosa's husband", null, emptyList(), today))
        assertEquals("New in your notes in October: Daniel (Mon 12 Oct) and Rosa (Thu 15 Oct).",
            HistoryRules.newPeople("October", listOf("Rosa" to d(10, 15), "Daniel" to d(10, 12)), today))
        assertEquals("No one new came up in your notes in March 2025.", HistoryRules.newPeople("March 2025", emptyList(), today))
        assertEquals("Daniel in your notes, 2 times from Mon 12 Oct to Sat 21 Nov:\n• Mon 12 Oct: “Coffee at the Bond Street café with Priya. " +
            "Her friend Daniel joined us — he's a sound engineer, really funny.”\n• Sat 21 Nov: “daniel's gig last night was brilliant”",
            HistoryRules.story("Daniel", notes, listOf("Daniel"), today))
    }

    @Test fun anEventIsSaidOrNot() {
        val notes = listOf(HistoryRules.Mention(d(3, 26), "Jonah from the studio is moving up there in my place."),
            HistoryRules.Mention(d(11, 13), "Tom says the Leeds studio opening is confirmed for the 25th."))
        assertEquals("Your notes don't say when Tom left Northlight.", HistoryRules.event("Tom", "leave", "Northlight", notes, listOf("Northlight"), today))
        val left = listOf(HistoryRules.Mention(d(4, 2), "Mo says he's leaving Acme Print at Easter."))
        assertEquals("On Thu 2 Apr you wrote: “Mo says he's leaving Acme Print at Easter.”",
            HistoryRules.event("Mo", "leave", "Acme Print", left, listOf("Acme Print"), today))
    }

    @Test fun decisionsWhoAndPeriods() {
        val notes = listOf(HistoryRules.Mention(d(3, 18), "Decided: I'm turning down the Leeds relocation. Tom wanted an answer by Friday."))
        assertEquals("On Wed 18 Mar you wrote: “Decided: I'm turning down the Leeds relocation.”",
            HistoryRules.event(null, "decide", "Leeds", notes, listOf("Leeds"), today))
        // Not found in so many words: the notes search looks instead.
        assertNull(HistoryRules.event(null, "decide", "Halcyon", emptyList(), listOf("Halcyon"), today))
        assertEquals("Your contact at Halcyon in June: Gemma (first in your notes on Wed 6 May: “My contact there is Gemma, who seems very organised.”).",
            HistoryRules.staff("contact", "Halcyon", "June", listOf("Gemma" to HistoryRules.Mention(d(5, 6), "Signed my first contract. My contact there is Gemma, who seems very organised.")), today))
        assertEquals("Your notes don't say who your boss at Acme was.", HistoryRules.staff("boss", "Acme", null, emptyList(), today))
        assertEquals("Your notes don't have anything from January.", HistoryRules.written("January", emptyList(), today))
        assertEquals("In the week of Mon 12 Oct you wrote 1 note:\n• Thu 15 Oct: “Called Daniel about the flat like I said I would. His sister is called Rosa.”",
            HistoryRules.written("the week of Mon 12 Oct", listOf(HistoryRules.Mention(d(10, 15), "Called Daniel about the flat like I said I would. His sister is called Rosa.")), today))
        assertEquals(d(10, 12), HistoryRules.date("12 October", today))
        assertEquals(d(10, 12), HistoryRules.date("October 12th", today))
    }

    @Test fun whereTheUserLivesByMemorysDates() {
        val now = HistoryRules.Place("Flat 3, 41 Ditchling Rise, Brighton", d(6, 3), null, null, null)
        val town = HistoryRules.Place("Brighton", d(3, 1), null, null, null)
        val next = HistoryRules.Place("Flat 2, 14 Marlow Terrace, Brighton", LocalDate.of(2027, 1, 9), null,
            "From 9 January my address will be Flat 2, 14 Marlow Terrace, Brighton.", d(11, 20))
        val places = listOf(now, town, next)
        assertEquals(Ask.Live(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 31), "January 2027"), HistoryRules.parse("Where will I live from January?", today))
        assertEquals("From Sat 9 Jan 2027 you'll live at Flat 2, 14 Marlow Terrace, Brighton (your note of Fri 20 Nov: " +
            "“From 9 January my address will be Flat 2, 14 Marlow Terrace, Brighton.”).",
            HistoryRules.live(HistoryRules.parse("Where will I live from January?", today) as Ask.Live, places, today))
        assertEquals("You're moving from Flat 3, 41 Ditchling Rise, Brighton to Flat 2, 14 Marlow Terrace, Brighton on Sat 9 Jan 2027 " +
            "(your note of Fri 20 Nov: “From 9 January my address will be Flat 2, 14 Marlow Terrace, Brighton.”).",
            HistoryRules.live(HistoryRules.parse("Where am I moving from in January?", today) as Ask.Live, places, today))
        assertEquals("You live at Flat 3, 41 Ditchling Rise, Brighton. From Sat 9 Jan 2027: Flat 2, 14 Marlow Terrace, Brighton " +
            "(your note of Fri 20 Nov: “From 9 January my address will be Flat 2, 14 Marlow Terrace, Brighton.”).",
            HistoryRules.live(HistoryRules.parse("Where do I live?", today) as Ask.Live, places, today))
        assertEquals("You lived at Brighton in April.", HistoryRules.live(HistoryRules.parse("Where did I live in April?", today) as Ask.Live, places, today))
        // Nothing known for then: another step may know.
        assertNull(HistoryRules.live(HistoryRules.parse("Where did I live in January?", today) as Ask.Live, places, today))
    }
}
