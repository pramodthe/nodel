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

    suspend fun run() {
        val graph = AppGraph.get(context)
        val names = runCatching { app.brain2.memory.KnownNames.read(graph.memory) }.getOrDefault(emptyList())
        graph.ai.warmUp(); graph.ai.decider.warmUp()
        var lfmOk = 0; var d1Ok = 0; var lfmMs = 0L; var d1Ms = 0L
        var left = 0; var lfmLeftOk = 0; var d1LeftOk = 0; var routerOk = 0
        for ((text, want) in cases) {
            val rules = RouterRules.quick(text, RouterRules.nameKeys(names))
            val t0 = SystemClock.elapsedRealtime()
            val lfm = runCatching { graph.ai.route(text).value.intent.trim().lowercase() }.getOrDefault("error")
            val t1 = SystemClock.elapsedRealtime()
            val named = names.filter { RouterRules.mentions(text, listOf(it)) }
            val probs = runCatching { graph.ai.decider.choose(app.brain2.agent.RouterPrompts.state(text, named),
                app.brain2.agent.RouterPrompts.QUESTION, app.brain2.agent.RouterPrompts.helpers()) }.getOrDefault(emptyMap())
            val t2 = SystemClock.elapsedRealtime()
            val d1 = probs.maxByOrNull { it.value }?.key ?: "error"
            // The router as the app runs it: rules, then d1. A told fact goes to memory, which learns it.
            val routed = graph.router.route(text).intent.name.lowercase()
            val wantRouted = if (want == "save") "memory" else want
            if (routed == wantRouted) routerOk++
            lfmMs += t1 - t0; d1Ms += t2 - t1
            if (lfm == want) lfmOk++
            if (d1 == want) d1Ok++
            if (rules == null) { left++; if (lfm == want) lfmLeftOk++; if (d1 == want) d1LeftOk++ }
            log("${if (d1 == want) "✓" else "✗"}d1 ${if (lfm == want) "✓" else "✗"}lfm \"$text\" want $want · rules ${rules?.name?.lowercase() ?: "-"} · " +
                "lfm $lfm ${t1 - t0} ms · d1 $d1 (%.2f) ${t2 - t1} ms · router $routed".format(probs[d1] ?: 0.0))
        }
        val n = cases.size
        log("[router] LFM3 $lfmOk/$n (avg ${lfmMs / n} ms) · d1 $d1Ok/$n (avg ${d1Ms / n} ms) · left by the rules: $left, " +
            "LFM3 $lfmLeftOk/$left, d1 $d1LeftOk/$left · the app's router (rules, then d1) $routerOk/$n")
        android.util.Log.i("Brain2Bench", "router lfm=$lfmOk d1=$d1Ok n=$n lfmMs=${lfmMs / n} d1Ms=${d1Ms / n} left=$left lfmLeft=$lfmLeftOk d1Left=$d1LeftOk")
    }

}
