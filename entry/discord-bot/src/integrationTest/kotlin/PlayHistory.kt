package com.lurkerbot

import java.time.Duration
import java.time.LocalDateTime
import kotlin.random.Random

/** Something that happens to a user or the bot. A state is what they do in a game, if they play. */
sealed interface Step {
    data class Wait(val duration: Duration) : Step

    /** Changes that happen at once, some of which may not change anything. */
    data class Play(val states: List<String?>) : Step

    /** Like [Play], but the bot is disconnected and only hears of it once it is back. */
    data class PlayWhileDisconnected(val states: List<String?>) : Step

    data object OptIn : Step

    data object OptOut : Step
}

/**
 * What should be recorded for a user, worked out from what they did instead of from what Discord
 * reports. It is deliberately simple, so that it can be checked by reading it.
 */
class ExpectedRecords(var now: LocalDateTime) {
    data class Session(val state: String, val begin: LocalDateTime, val end: LocalDateTime? = null)

    val finished = mutableListOf<Session>()
    var open: Session? = null
        private set

    var state: String? = null
        private set

    private var optedIn = false

    fun apply(step: Step) {
        when (step) {
            is Step.Wait -> now += step.duration
            is Step.Play -> step.states.forEach(::update)
            is Step.PlayWhileDisconnected -> step.states.forEach(::update)
            Step.OptIn -> optedIn = true
            Step.OptOut -> {
                optedIn = false
                open = null
            }
        }
    }

    private fun update(newState: String?) {
        state = newState
        if (!optedIn) return

        open?.let {
            if (it.state != newState) {
                if (Duration.between(it.begin, now) >= Duration.ofSeconds(5)) {
                    finished += it.copy(end = now)
                }
                open = null
            }
        }
        beginIfPlaying()
    }

    /** The bot forgets open sessions, and begins new ones for the games it finds in progress. */
    fun restart() {
        open = null
        if (optedIn) beginIfPlaying()
    }

    private fun beginIfPlaying() {
        if (open == null) open = state?.let { Session(it, now) }
    }
}

fun Random.nextSteps(count: Int): List<Step> =
    List(count) {
        when (nextInt(20)) {
            in 0..6 ->
                Step.Wait(listOf(1L, 4L, 5L, 60L, 3600L).random(this).let(Duration::ofSeconds))
            in 7..14 -> Step.Play(nextStates())
            15 -> Step.PlayWhileDisconnected(nextStates())
            in 16..18 -> Step.OptIn
            else -> Step.OptOut
        }
    }

private fun Random.nextStates(): List<String?> =
    List(nextInt(1, 7)) { listOf(null, "Drafting", "Playing", "Waiting").random(this) }
