package app.brain2.memory

/**
 * Put this in the coroutine context of a memory call to keep it on the phone whatever the user's setting, e.g.
 * `withContext(OnDeviceOnly()) { writer.write(session, messages) }` for a note about health.
 */
class OnDeviceOnly : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
    companion object Key : kotlin.coroutines.CoroutineContext.Key<OnDeviceOnly>
}
