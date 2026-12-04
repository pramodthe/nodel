package app.brain2.config

import app.brain2.retrieval.RankerWeights
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Runtime tuning (design.md §11, R18): how much context Ask reads and how the ranker weighs its signals.
 *
 * Every value is a bundled default; nothing is fetched. The models are not here: the phone's model is fixed
 * (Qwen3.5-4B) and the cloud model is the user's Fireworks setting (You screen).
 *
 * @property askContextChars The most characters of note pieces Ask reads for one answer, e.g. 5000.
 * @property ranker The hybrid ranker's weights.
 * @property source Where the values came from, shown on the settings screen.
 */
data class Policy(
    val askContextChars: Int = 5_000,
    val ranker: RankerWeights = RankerWeights(),
    val source: String = "bundled defaults",
)

/** Holds the current [Policy] for screens and services to read or follow. */
class PolicyRepository {
    private val _policy = MutableStateFlow(Policy())

    /** The policy, to follow for changes. */
    val policy: StateFlow<Policy> = _policy

    /** The policy now. */
    val current get() = _policy.value
}
