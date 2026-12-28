package com.lurkerbot

import com.google.common.truth.Truth.assertThat
import java.util.Collections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test

class EventsInOrderTest {
    private val log = Collections.synchronizedList(mutableListOf<String>())

    @Test
    fun `An event waits until the one before it is handled`() =
        runBlocking<Unit> {
            flowOf(30L, 10L, 0L)
                .handleInOrder(this) {
                    log += "begin $it"
                    delay(it)
                    log += "end $it"
                }
                .join()

            assertThat(log)
                .containsExactly("begin 30", "end 30", "begin 10", "end 10", "begin 0", "end 0")
                .inOrder()
        }

    @Test
    fun `Events after one that fails are still handled`() =
        runBlocking<Unit> {
            flowOf("error", "cancellation", "fine")
                .handleInOrder(this) {
                    when (it) {
                        "error" -> throw IllegalStateException(it)
                        "cancellation" -> throw CancellationException(it)
                        else -> log += it
                    }
                }
                .join()

            assertThat(log).containsExactly("fine")
        }

    @Test
    fun `Cancelling stops the event being handled and drops the rest`() =
        runBlocking<Unit> {
            val started = Channel<Unit>()
            val events = Channel<String>(Channel.UNLIMITED)
            events.send("first")
            events.send("second")
            val job =
                events.receiveAsFlow().handleInOrder(this) {
                    log += it
                    started.send(Unit)
                    awaitCancellation()
                }

            started.receive()
            withTimeout(5000) { job.cancelAndJoin() }

            assertThat(log).containsExactly("first")
        }
}
