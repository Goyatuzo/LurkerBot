package com.lurkerbot

import io.github.oshai.kotlinlogging.KotlinLogging
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

private val logger = KotlinLogging.logger {}

/**
 * Handles one event at a time, in the order they arrive. Kord's own `on` handles them side by side,
 * so an update could overtake the one before it. An event whose handling fails is logged and
 * skipped.
 *
 * A slow event holds up the ones behind it, so [handle] is also told when the event arrived.
 */
fun <T> Flow<T>.handleInOrder(
    scope: CoroutineScope,
    handle: suspend (event: T, arrivedAt: LocalDateTime) -> Unit,
): Job = map {
    it to LocalDateTime.now()
}
    .buffer(Channel.UNLIMITED)
    .onEach { (event, arrivedAt) ->
        try {
            handle(event, arrivedAt)
        } catch (ex: Throwable) {
            // Only stops when the scope does. A timeout inside the handler looks like a
            // cancellation too, and must not end the handling of all later events.
            currentCoroutineContext().ensureActive()
            logger.error(ex) { "An event couldn't be handled" }
        }
    }
    .launchIn(scope)
