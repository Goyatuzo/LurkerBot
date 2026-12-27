package com.lurkerbot.mongodb.gameTime

import com.google.common.truth.Truth.assertThat
import com.lurkerbot.core.response.GameTimeDetailedSum
import com.lurkerbot.core.response.GameTimeSum
import com.lurkerbot.mongodb.MongoIntegrationTest
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Date
import java.util.TimeZone
import kotlinx.datetime.toKotlinLocalDateTime
import org.junit.Test

class KMongoTimerRepositoryTest : MongoIntegrationTest() {
    private val repository = KMongoTimerRepository(mongoClient)

    private val noon = LocalDateTime.of(2022, 1, 1, 12, 0)

    private fun withTimeZone(id: String, block: () -> Unit) {
        val original = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(id))
        try {
            block()
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun `Totals per game are in hours, longest first, for one user`() {
        repository.saveTimeRecord(timeRecord(noon, noon.plusMinutes(30), "Chess"))
        repository.saveTimeRecord(timeRecord(noon, noon.plusHours(1), "Dota 2"))
        repository.saveTimeRecord(timeRecord(noon, noon.plusMinutes(90), "Dota 2"))
        repository.saveTimeRecord(timeRecord(noon, noon.plusHours(9), "Dota 2", userId = "5678"))

        val totals = repository.getSummedTimeRecordsFor("1234", noon)

        assertThat(totals.map { it.gameName to it.time })
            .containsExactly("Dota 2" to 2.5, "Chess" to 0.5)
            .inOrder()
        assertThat(totals.last().date).isEqualTo(noon.plusMinutes(30).toKotlinLocalDateTime())
    }

    @Test
    fun `Totals per game include sessions that end at or after the start date`() {
        val from = noon
        repository.saveTimeRecord(timeRecord(from.minusHours(2), from.minusNanos(1_000_000)))
        assertThat(repository.getSummedTimeRecordsFor("1234", from)).isEmpty()

        // A session that began earlier counts in full.
        repository.saveTimeRecord(timeRecord(from.minusHours(2), from))
        assertThat(repository.getSummedTimeRecordsFor("1234", from).map { it.time })
            .containsExactly(2.0)
    }

    @Test
    fun `Totals per day cover all users and go by the day a session ended`() {
        val lateEvening = LocalDateTime.of(2022, 1, 1, 23, 0)
        repository.saveTimeRecord(timeRecord(noon, noon.plusHours(1), userId = "1234"))
        repository.saveTimeRecord(timeRecord(noon, noon.plusHours(2), userId = "5678"))
        repository.saveTimeRecord(timeRecord(noon, noon.plusHours(4), "Chess"))
        repository.saveTimeRecord(timeRecord(lateEvening, lateEvening.plusHours(2)))
        // One session ends exactly at the start date and counts in full. The other ends before it.
        repository.saveTimeRecord(timeRecord(noon.minusHours(3), noon))
        repository.saveTimeRecord(timeRecord(noon.minusHours(9), noon.minusHours(1)))

        assertThat(repository.getGroupedTimeRecordsByDate(noon))
            .containsExactly(
                GameTimeSum("Dota 2", kotlinx.datetime.LocalDateTime(2022, 1, 1, 0, 0), 6.0),
                GameTimeSum("Chess", kotlinx.datetime.LocalDateTime(2022, 1, 1, 0, 0), 4.0),
                GameTimeSum("Dota 2", kotlinx.datetime.LocalDateTime(2022, 1, 2, 0, 0), 2.0),
            )
            .inOrder()
    }

    @Test
    fun `Totals within a game are per combination of details, longest first`() {
        val end = noon.plusHours(1)
        repository.saveTimeRecord(timeRecord(noon, end))
        repository.saveTimeRecord(timeRecord(noon, noon.plusHours(2)))
        repository.saveTimeRecord(timeRecord(noon, noon.plusHours(5), gameDetail = "Casual"))
        repository.saveTimeRecord(timeRecord(noon, noon.plusHours(6), gameState = "Drafting"))
        repository.saveTimeRecord(timeRecord(noon, noon.plusHours(7), largeAssetText = "lv8"))
        repository.saveTimeRecord(timeRecord(noon, noon.plusHours(8), smallAssetText = "Lina"))
        repository.saveTimeRecord(timeRecord(noon, end, "Chess"))
        repository.saveTimeRecord(timeRecord(noon, end, userId = "5678"))
        // One session ends exactly at the start date and counts in full. The other ends before it.
        repository.saveTimeRecord(timeRecord(noon.minusHours(1), noon))
        repository.saveTimeRecord(timeRecord(noon.minusHours(2), noon.minusHours(1)))

        assertThat(repository.getSummedGameTimeRecordsFor("1234", "Dota 2", noon))
            .containsExactly(
                GameTimeDetailedSum(8.0, "Playing", "Ranked", "Lina", "lv7"),
                GameTimeDetailedSum(7.0, "Playing", "Ranked", "Axe", "lv8"),
                GameTimeDetailedSum(6.0, "Drafting", "Ranked", "Axe", "lv7"),
                GameTimeDetailedSum(5.0, "Playing", "Casual", "Axe", "lv7"),
                GameTimeDetailedSum(4.0, "Playing", "Ranked", "Axe", "lv7"),
            )
            .inOrder()
    }

    @Test
    fun `Records without details are totalled together with null details`() {
        val record =
            timeRecord(
                noon,
                noon.plusHours(1),
                gameDetail = null,
                gameState = null,
                largeAssetText = null,
                smallAssetText = null,
            )
        repository.saveTimeRecord(record)
        repository.saveTimeRecord(record)

        assertThat(repository.getSummedGameTimeRecordsFor("1234", "Dota 2", noon))
            .containsExactly(GameTimeDetailedSum(2.0, null, null, null, null))
        assertThat(repository.mostRecentEntries("1234", 1)).containsExactly(record)
    }

    @Test
    fun `The most recent entries are the user's last sessions to end, newest first`() {
        val oldest = timeRecord(noon, noon.plusHours(1))
        val middle = timeRecord(noon, noon.plusHours(2))
        val newest = timeRecord(noon, noon.plusHours(3))
        listOf(middle, newest, oldest).forEach(repository::saveTimeRecord)
        repository.saveTimeRecord(timeRecord(noon, noon.plusHours(4), userId = "5678"))

        assertThat(repository.mostRecentEntries("1234", 2))
            .containsExactly(newest, middle)
            .inOrder()
        assertThat(repository.mostRecentEntries("1234", 8)).hasSize(3)
    }

    @Test
    fun `Times keep their wall-clock value, stored as UTC, in any server time zone`() {
        // This time doesn't exist in New York, where the clocks skip from 02:00 to 03:00.
        val begin = LocalDateTime.of(2022, 3, 13, 2, 30, 0, 123_000_000)
        val record = timeRecord(begin, begin.plusHours(1))

        for (zone in listOf("UTC", "America/New_York", "Asia/Tokyo")) {
            emptyDatabase()
            withTimeZone(zone) {
                repository.saveTimeRecord(record)

                val stored = rawCollection("game_time").find().single()
                assertThat(stored["sessionBegin"])
                    .isEqualTo(Date.from(begin.toInstant(ZoneOffset.UTC)))
                assertThat(repository.mostRecentEntries("1234", 1)).containsExactly(record)
                assertThat(repository.getSummedTimeRecordsFor("1234", record.sessionEnd)).hasSize(1)
                assertThat(
                        repository.getSummedTimeRecordsFor(
                            "1234",
                            record.sessionEnd.plusSeconds(1),
                        ),
                    )
                    .isEmpty()
            }
        }
    }
}
