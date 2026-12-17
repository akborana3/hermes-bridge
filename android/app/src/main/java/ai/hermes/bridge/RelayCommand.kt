package ai.hermes.bridge

/** One command on one socket. Only the transition out of WAITING can win. */
internal class RelayCommand(private val id: Any) {
    private enum class State { WAITING, CANCELLED, DISPATCHED }
    private var state = State.WAITING
    private var deny: (() -> Unit)? = null

    // A cancel frame can arrive before Android finishes preparing the review card.
    @Synchronized fun onReview(dismiss: () -> Unit) {
        if (state == State.WAITING) deny = dismiss else dismiss()
    }

    @Synchronized fun cancel(requestId: Any? = id) {
        if (requestId != id || state != State.WAITING) return
        state = State.CANCELLED
        deny?.invoke()
        deny = null
    }

    @Synchronized fun beginDispatch(): Boolean {
        if (state != State.WAITING) return false
        deny = null
        state = State.DISPATCHED
        return true
    }
}
