package com.lurkerbot

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

private val logger = KotlinLogging.logger {}

/**
 * Handles one event at a time, in the order they arrive. Kord's own `on` handles them side by side,
 * so an update could overtake the one before it. An event whose handling fails is logged and
 * skipped.
 */
fun <T> Flow<T>.handleInOrder(scope: CoroutineScope, handle: suspend (T) -> Unit): Job =
    buffer(Channel.UNLIMITED)
        .onEach { event ->
            try {
                handle(event)
            } catch (ex: Throwable) {
                // Only stops when the scope does. A timeout inside the handler looks like a
                // cancellation too, and must not end the handling of all later events.
                currentCoroutineContext().ensureActive()
                logger.error(ex) { "An event couldn't be handled" }
            }
        }
        .launchIn(scope)
