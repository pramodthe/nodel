package app.brain2.config

import app.brain2.retrieval.RankerWeights
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Runtime policy (design.md §11, R18): bundled defaults, all on the phone. */
data class Policy(
    val reflectEnabled: Boolean = true,
    val deeplookEnabled: Boolean = true,
    val reflectIncludeRelationshipLabels: Boolean = true,
    val askContextChars: Int = 5_000,
    val ranker: RankerWeights = RankerWeights(),
    val source: String = "bundled defaults",
)

class PolicyRepository {
    private val _policy = MutableStateFlow(Policy())
    val policy: StateFlow<Policy> = _policy
    val current get() = _policy.value

    fun start() {}
}
