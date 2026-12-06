package app.brain2.spike

import android.content.Context
import android.os.SystemClock
import app.brain2.AppGraph
import app.brain2.agent.RouterRules
import app.brain2.agent.route

/**
 * Debug builds only: the router's model step, LFM3 against d1, on messages with a known right answer.
 *
 * For each message: what the rules decide (most messages never reach a model), then what each model says when asked
 * alone, and how long it took. Accuracy is counted on every message for both models, and separately on the ones the
 * rules leave to a model. Started with `--es spike router`; results in logcat, tag Brain2Bench. The right answers are the author's judgement.
 */
class RouterBench(private val context: Context, private val log: (String) -> Unit) {
    private val cases = listOf(
        // Make the phone do something.
        "can you make it brighter in here" to "device", "wake me at 6:45 tomorrow" to "device", "I need some light" to "device",
        "call mum" to "device", "text Priya that I'm running late" to "device", "how do I get to Brighton station" to "device",
        "play some jazz" to "device", "turn the volume down a bit" to "device", "take a selfie" to "device",
        // About the user's own life, asked.
        "what did Priya say about the flat" to "memory", "when is my next appointment" to "memory",
        "who recommended the hotel" to "memory", "what did I spend at Argos" to "memory", "did I ever reply to Tom" to "memory",
        "where did I put the spare key" to "memory", "what's my sister's name" to "memory",
        "what was the name of that ramen place" to "memory",
        // Food, weight, movement.
        "how many calories have I had today" to "health", "am I on track with my weight" to "health",
        "how many steps did I do" to "health", "log 2 eggs and toast" to "health", "what should I eat to hit my protein goal" to "health",
        // Told, to keep.
        "the spare key is under the blue pot" to "save", "I lent Jonah 60 pounds" to "save",
        "my passport expires in March" to "save", "Priya's birthday is on the 3rd of May" to "save", "parked on level 3" to "save",
        // Anything else.
        "what's the capital of Peru" to "general", "tell me a joke" to "general", "explain photosynthesis briefly" to "general",
        "write a haiku about rain" to "general", "how many grams in an ounce" to "general", "thanks!" to "general",
        "is it rude to text after 10pm" to "general", "translate good morning into Spanish" to "general",
        "who wrote Pride and Prejudice" to "general", "what's a good name for a cat" to "general",
        "how long do I boil an egg" to "general", "what does procrastinate mean" to "general",
    )

    // The router prompt's own descriptions (RouterPrompts.route), as d1's options.
    private val options = mapOf(
        "device" to "The user wants the phone to DO something now: alarm, timer, flashlight, calendar, call, text, email, maps, " +
            "directions, settings, music, volume, open an app, take a photo.",
        "memory" to "The user ASKS about their OWN life: their notes, people they know, what they did, said, decided, bought or " +
            "promised, or plans they made.",
        "health" to "The user's own food, calories, diet, weight, steps, exercise or fitness.",
        "save" to "The user TELLS Nodel something about their life to keep, and asks nothing: a fact, a plan, what happened, a " +
            "promise, a number, where they put something. Never a request or a command.",
        "general" to "Anything else: facts about the world, explanations, advice, writing help, maths, jokes, chit-chat.",
    )

    suspend fun run() {
        val graph = AppGraph.get(context)
        val names = runCatching { app.brain2.memory.KnownNames.read(graph.memory) }.getOrDefault(emptyList())
        graph.ai.warmUp(); graph.ai.decider.warmUp()
        var lfmOk = 0; var d1Ok = 0; var lfmMs = 0L; var d1Ms = 0L
        var left = 0; var lfmLeftOk = 0; var d1LeftOk = 0
        for ((text, want) in cases) {
            val rules = RouterRules.quick(text, RouterRules.nameKeys(names))
            val t0 = SystemClock.elapsedRealtime()
            val lfm = runCatching { graph.ai.route(text).value.intent.trim().lowercase() }.getOrDefault("error")
            val t1 = SystemClock.elapsedRealtime()
            val probs = runCatching { graph.ai.decider.choose(state(text, names), "Which helper should handle this message?", options) }
                .getOrDefault(emptyMap())
            val t2 = SystemClock.elapsedRealtime()
            val d1 = probs.maxByOrNull { it.value }?.key ?: "error"
            lfmMs += t1 - t0; d1Ms += t2 - t1
            if (lfm == want) lfmOk++
            if (d1 == want) d1Ok++
            if (rules == null) { left++; if (lfm == want) lfmLeftOk++; if (d1 == want) d1LeftOk++ }
            log("${if (d1 == want) "✓" else "✗"}d1 ${if (lfm == want) "✓" else "✗"}lfm \"$text\" want $want · rules ${rules?.name?.lowercase() ?: "-"} · " +
                "lfm $lfm ${t1 - t0} ms · d1 $d1 (%.2f) ${t2 - t1} ms".format(probs[d1] ?: 0.0))
        }
        val n = cases.size
        log("[router] LFM3 $lfmOk/$n (avg ${lfmMs / n} ms) · d1 $d1Ok/$n (avg ${d1Ms / n} ms) · left by the rules: $left, " +
            "LFM3 $lfmLeftOk/$left, d1 $d1LeftOk/$left")
        android.util.Log.i("Brain2Bench", "router lfm=$lfmOk d1=$d1Ok n=$n lfmMs=${lfmMs / n} d1Ms=${d1Ms / n} left=$left lfmLeft=$lfmLeftOk d1Left=$d1LeftOk")
    }

    // The message, and the names in it that memory knows (they make a question about the user's own life).
    private fun state(text: String, names: List<String>): String {
        val named = names.filter { RouterRules.mentions(text, listOf(it)) }
        return "Message: $text" + if (named.isEmpty()) "" else "\nIn the user's memory: " + named.joinToString("; ")
    }

}
