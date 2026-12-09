package app.nodel.health

/**
 * What a health message asks for, decided by rules on the phone (task 54). Logging food, logging weight and
 * questions about today's numbers are answered from the user's own logs, never guessed by a model.
 */
sealed interface HealthRequest {
    /** "Log two eggs and toast for breakfast", "I had a slice of pizza". [meal] when said. */
    data class LogFood(val food: String, val meal: String?) : HealthRequest
    data class LogWeight(val kg: Double) : HealthRequest
    /** A question about the numbers: what, over which period. */
    data class Query(val what: What, val period: Period) : HealthRequest
    /** "Open health", "show my health". */
    data object Open : HealthRequest
    /** Anything else about food, diet, weight or movement: answered by the phone's model over the health log. */
    data class Ask(val question: String) : HealthRequest

    enum class What { CALORIES, BURNED, STEPS, PROTEIN, MACROS, MEALS, WEIGHT, GOAL, SUMMARY }
    enum class Period { TODAY, YESTERDAY, WEEK }
}

object HealthRules {
    private const val MEAL = "breakfast|lunch|dinner|supper|tea|brunch|a snack|snack|dessert"
    private val LOG_VERB = Regex("^(?:please )?(log|track|add|record|count)\\s+(?:that\\s+)?(?:i\\s+(?:had|ate|drank)\\s+)?(.+?)(\\s+(?:to|in|into)\\s+(?:my\\s+)?(?:food diary|food log|food|diary|calories|log))?(?:\\s+(?:for|at)\\s+($MEAL))?$")
    /** Things people "add" that aren't food: "add milk to my shopping list", "add Rosa to my contacts", "add lunch to my calendar". */
    private val NOT_A_MEAL = Regex("\\b(?:calendar|schedule|agenda|contacts?|shopping list|to-?do list|list|basket|cart|playlist|queue|alarm|timer|note|notes)\\b")
    private val ATE = Regex("^(?:i\\s+)?(?:just\\s+)?(?:had|ate|drank|eaten)\\s+(.+?)\\s+(?:for|at)\\s+($MEAL)$")
    private val ATE_PLAIN = Regex("^(?:i\\s+)?(?:just\\s+)?(?:ate|drank)\\s+(.+)$")
    private val FOR_MEAL_FIRST = Regex("^(?:for|at)\\s+($MEAL)\\s+i\\s+(?:had|ate|drank)\\s+(.+)$")
    private val WEIGHT = Regex("^(?:log\\s+|record\\s+)?(?:i\\s+(?:weigh|am|'m)|my\\s+weight\\s+(?:is|was|today is)|weight(?:\\s+today)?\\s*(?:is|:)?|i weighed)\\s+(\\d{2,3}(?:\\.\\d)?)\\s*(kg|kgs|kilos?|lbs?|pounds?)?(?:\\s+today)?$")
    private val FOODISH = Regex("\\b(?:calorie|kcal|protein|carb|fat|fibre|fiber|sugar|meal|food|ate|eaten|eat|breakfast|lunch|dinner|snack)s?\\b")
    /** "What did I eat for lunch / today?" — but not "what did I eat at Dishoom with Priya?" (a memory question). */
    private val MEALS = Regex("^what did i (?:eat|have)(?: for (?:breakfast|lunch|dinner|supper))?(?: today| yesterday| this week)?$")
    private val NOT_FOOD = Regex("\\b(?:meeting|call|chat|argument|idea|dream|seizure|appointment|time|day|week|fun|go|look|word|friends?|family|colleagues?|team|boss)\\b")
    /** "with Tom", "with my sister": a social sentence, not food ("porridge with a banana" is food). Checked on the original casing. */
    private val WITH_PERSON = Regex("\\bwith (?:[A-Z][a-z]+|(?:my|his|her|their|our) (?:friend|mum|mom|dad|sister|brother|partner|wife|husband|boyfriend|girlfriend|colleague|team|boss|family|kids?|son|daughter)s?)\\b")

    private val TOPIC = Regex("\\b(?:calories?|kcal|protein|carbs?|carbohydrates?|fibre|fiber|sugars?|macros?|diet|dieting|nutrition|nutritious|" +
        "meals?|snacks?|breakfast|lunch|dinner|supper|eat|eating|ate|food|foods|hungry|healthy|healthier|unhealthy|weight|weigh|bmi|" +
        "steps|exercise|exercising|workout|work out|gym|fitness|cardio|running|jog|jogging|burn|burned|burnt)\\b")
    /**
     * Past-tense life questions ("when did I last go to the gym?") are about notes: the memory agent. So is "what did I…"
     * unless it asks what the user ate, had, drank, weighed or burned ("What did I decide about the gym in October?" went to
     * Health, which answered with today's step goal). So is when or where a meal is, and a family member's meal ("When is
     * Mum's 60th lunch?"): an event, not what the user ate.
     */
    private val LIFE = Regex("^(?:when|where|who|why|with whom) (?:did|was|were|do) i\\b|^what (?:did|have) i (?!eat|ate|have|had|drink|drank|weigh|burn|log)|\\bwith (?:my |a )?(?:friend|mum|mom|dad|sister|brother|partner|colleague)|" +
        "^(?:when|where)(?:'s| is| was| are| will)\\b|\\b(?:mum|mom|mother|dad|father|nan|gran|grandma|grandad)'s (?:\\w+ )?(?:lunch|dinner|breakfast|brunch|supper)\\b")

    /** Is this about the user's own food, diet, weight or movement? (Names are checked by the router.) */
    fun isHealthTopic(text: String): Boolean {
        val t = norm(text)
        return TOPIC.containsMatchIn(t) && !LIFE.containsMatchIn(t) && !Regex("^(?:remind|note|add a reminder|set|schedule)\\b").containsMatchIn(t)
    }

    fun norm(text: String) = text.lowercase().replace('’', '\'').replace(Regex("[?!.]+$"), "").replace(Regex("\\s+"), " ").trim()

    fun parse(text: String): HealthRequest? {
        val t = norm(text)
        val social = WITH_PERSON.containsMatchIn(text.replace(Regex("^I\\b"), "i"))
        WEIGHT.find(t)?.let { m ->
            val v = m.groupValues[1].toDoubleOrNull() ?: return null
            val unit = m.groupValues[2]
            val kg = if (unit.startsWith("lb") || unit.startsWith("pound")) v * 0.4536 else v
            if (kg in 25.0..300.0) return HealthRequest.LogWeight(Math.round(kg * 10) / 10.0)
        }
        FOR_MEAL_FIRST.find(t)?.let { return HealthRequest.LogFood(it.groupValues[2], meal(it.groupValues[1])) }
        LOG_VERB.find(t)?.takeIf { m ->
            // "Add" and "record" are everyday verbs: they log food only with a food target ("to my food diary") or a meal ("for lunch").
            !NOT_A_MEAL.containsMatchIn(t) && (m.groupValues[1] !in setOf("add", "record") || m.groupValues[3].isNotEmpty() || m.groupValues[4].isNotEmpty())
        }?.let { m ->
            val food = m.groupValues[2].trim()
            // "add a reminder…", "log my mood" are not food.
            if (!Regex("^(?:a |an |my |the )?(?:reminder|note|event|alarm|timer|task|to-?do|contact|mood|weight|sleep|period|run|walk|workout|thought|idea)s?\\b").containsMatchIn(food) && food.isNotBlank())
                return HealthRequest.LogFood(food, m.groupValues[4].takeIf { it.isNotEmpty() }?.let(::meal))
        }
        ATE.find(t)?.let { m -> if (!social && !NOT_FOOD.containsMatchIn(m.groupValues[1])) return HealthRequest.LogFood(m.groupValues[1], meal(m.groupValues[2])) }
        ATE_PLAIN.find(t)?.let { m -> if (!social && !NOT_FOOD.containsMatchIn(m.groupValues[1])) return HealthRequest.LogFood(m.groupValues[1], null) }
        return query(t)
    }

    private fun meal(w: String) = when { w.contains("breakfast") || w == "brunch" -> "breakfast"; w == "lunch" -> "lunch"
        w == "dinner" || w == "supper" || w == "tea" -> "dinner"; else -> "snack" }

    private fun query(t: String): HealthRequest? {
        if (Regex("^(?:open|show)(?: me)? (?:my )?(?:health|calories|food diary|food log)$").matches(t)) return HealthRequest.Open
        val period = when {
            Regex("\\byesterday\\b").containsMatchIn(t) -> HealthRequest.Period.YESTERDAY
            Regex("\\b(?:this week|last 7 days|past week|the week|weekly|each day this week|every day this week)\\b").containsMatchIn(t) -> HealthRequest.Period.WEEK
            else -> HealthRequest.Period.TODAY
        }
        val q = Regex("^(?:how|what|what's|whats|did|have|am|was|show|tell|give|list|do|is|are)\\b").containsMatchIn(t)
        if (!q) return null
        val what = when {
            Regex("\\bhow many steps\\b|\\bsteps (?:today|yesterday|this week|did|have)\\b|\\bstep (?:count|goal)\\b|\\bmy steps\\b").containsMatchIn(t) -> HealthRequest.What.STEPS
            Regex("\\b(?:burn(?:ed|t)?|active calories|calories out)\\b").containsMatchIn(t) -> HealthRequest.What.BURNED
            Regex("\\bprotein\\b").containsMatchIn(t) -> HealthRequest.What.PROTEIN
            Regex("\\b(?:macros?|carbs|carbohydrates?|fibre|fiber|sugars?)\\b|\\bfat (?:have|did|today|this)|\\bhow much fat\\b").containsMatchIn(t) -> HealthRequest.What.MACROS
            Regex("\\b(?:what(?:'s| is) my weight|how much do i weigh|my weight\\b|weigh-?ins?|(?:have|did) i (?:lost|lose|gained|gain|put on) (?:any )?weight)").containsMatchIn(t) -> HealthRequest.What.WEIGHT
            MEALS.matches(t) || Regex("\\bfood (?:diary|log)\\b").containsMatchIn(t) -> HealthRequest.What.MEALS
            Regex("\\b(?:on track|goal|target|budget|left|remaining|over|under)\\b").containsMatchIn(t) && Regex("\\b(?:calories|kcal|eating|food|diet)\\b").containsMatchIn(t) -> HealthRequest.What.GOAL
            Regex("\\b(?:calories|kcal)\\b|\\bhow much (?:have i eaten|did i eat)\\b").containsMatchIn(t) -> HealthRequest.What.CALORIES
            Regex("\\b(?:my health|health summary|how healthy)\\b").containsMatchIn(t) -> HealthRequest.What.SUMMARY
            else -> return null
        }
        return HealthRequest.Query(what, period)
    }
}
