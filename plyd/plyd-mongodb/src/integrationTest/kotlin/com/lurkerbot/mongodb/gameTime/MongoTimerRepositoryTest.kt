package com.lurkerbot.mongodb.gameTime

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.lurkerbot.core.response.GameTimeDetailedSum
import com.lurkerbot.core.response.GameTimeSum
import com.lurkerbot.mongodb.MongoIntegrationTest
import com.mongodb.ConnectionString
import com.mongodb.MongoClientSettings
import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.exists
import com.mongodb.kotlin.client.MongoClient
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Date
import java.util.TimeZone
import kotlin.random.Random
import kotlinx.datetime.toKotlinLocalDateTime
import org.bson.BsonUndefined
import org.bson.Document
import org.junit.After
import org.junit.Before
import org.junit.Test

/** After each test, this also checks that every query the repository made used an index. */
class MongoTimerRepositoryTest : MongoIntegrationTest() {
    private val repository = MongoTimerRepository(repositoryClient(connectionString))

    private val noon = LocalDateTime.of(2022, 1, 1, 12, 0)

    @Before
    fun recordQueries() {
        createGameTimeIndexes(mongoClient)
        setProfilingLevel(2)
    }

    @After
    fun checkThatQueriesUsedAnIndex() {
        setProfilingLevel(0)
        val queries =
            rawCollection("system.profile")
                .find(and(eq("appName", REPOSITORY), exists("planSummary")))
                .toList()

        assertThat(queries).isNotEmpty()
        queries.forEach {
            assertWithMessage("How MongoDB ran ${it["command"]}")
                .that(it.getString("planSummary"))
                .doesNotContain("COLLSCAN")
        }
    }

    /** At level 2, MongoDB records everything it runs in `system.profile`. */
    private fun setProfilingLevel(level: Int) {
        mongoClient.getDatabase("lurker-bot").runCommand(Document("profile", level))
    }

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
        // Enough games that they don't come back in the right order by luck
        val others = (3..12).map { "Game $it" to it.toDouble() }.shuffled(Random(1))
        others.forEach { (game, hours) ->
            repository.saveTimeRecord(timeRecord(noon, noon.plusHours(hours.toLong()), game))
        }

        val totals = repository.getSummedTimeRecordsFor("1234", noon)

        assertThat(totals.map { it.gameName to it.time })
            .containsExactlyElementsIn(
                others.sortedByDescending { it.second } + listOf("Dota 2" to 2.5, "Chess" to 0.5),
            )
            .inOrder()
        assertThat(totals.last().date).isEqualTo(noon.plusMinutes(30).toKotlinLocalDateTime())
    }

    @Test
    fun `Totals per game have the date the first session ended`() {
        listOf(2L, 1L, 3L).forEach {
            repository.saveTimeRecord(timeRecord(noon, noon.plusHours(it)))
        }

        assertThat(repository.getSummedTimeRecordsFor("1234", noon).map { it.date })
            .containsExactly(noon.plusHours(1).toKotlinLocalDateTime())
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
            // Keeps the indexes
            rawCollection("game_time").deleteMany(Document())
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

    /** The bot stored these fields before it was rewritten in Kotlin. */
    private fun oldRecord(begin: LocalDateTime, end: LocalDateTime) =
        Document("sessionBegin", Date.from(begin.toInstant(ZoneOffset.UTC)))
            .append("sessionEnd", Date.from(end.toInstant(ZoneOffset.UTC)))
            .append("gameName", "League of Legends")
            .append("userId", "1234")
            .append("gameDetail", "Ranked")
            .append("gameState", null)
            .append("gameType", "Ahri")

    @Test
    fun `Old records with missing and unknown fields can be read`() {
        rawCollection("game_time")
            .insertOne(
                oldRecord(noon, noon.plusHours(1)).append("smallAssetText", BsonUndefined()),
            )

        assertThat(repository.mostRecentEntries("1234", 1))
            .containsExactly(
                timeRecord(
                    noon,
                    noon.plusHours(1),
                    "League of Legends",
                    gameDetail = "Ranked",
                    gameState = null,
                    largeAssetText = null,
                    smallAssetText = null,
                ),
            )
        assertThat(repository.getSummedTimeRecordsFor("1234", noon))
            .containsExactly(
                GameTimeSum(
                    "League of Legends",
                    noon.plusHours(1).toKotlinLocalDateTime(),
                    1.0,
                ),
            )
        assertThat(repository.getSummedGameTimeRecordsFor("1234", "League of Legends", noon))
            .containsExactly(GameTimeDetailedSum(1.0, null, "Ranked", null, null))
    }

    @Test
    fun `A record without a start counts as no time instead of failing`() {
        rawCollection("game_time")
            .insertOne(oldRecord(noon, noon.plusHours(1)).apply { remove("sessionBegin") })

        assertThat(repository.getSummedTimeRecordsFor("1234", noon).map { it.time })
            .containsExactly(0.0)
        assertThat(repository.getSummedGameTimeRecordsFor("1234", "League of Legends", noon))
            .containsExactly(GameTimeDetailedSum(0.0, null, "Ranked", null, null))
    }

    @Test
    fun `Text that was stored as a number can be read`() {
        rawCollection("game_time")
            .insertOne(oldRecord(noon, noon.plusHours(1)).append("gameName", 2048))

        assertThat(repository.mostRecentEntries("1234", 1).map { it.gameName })
            .containsExactly("2048")
        assertThat(repository.getSummedTimeRecordsFor("1234", noon).map { it.gameName })
            .containsExactly("2048")
    }

    private companion object {
        const val REPOSITORY = "repository"

        private var client: MongoClient? = null

        /** Has a name of its own, to tell the repository's queries from the ones in these tests. */
        fun repositoryClient(connectionString: String): MongoClient =
            client
                ?: MongoClient.create(
                        MongoClientSettings.builder()
                            .applyConnectionString(ConnectionString(connectionString))
                            .applicationName(REPOSITORY)
                            .build(),
                    )
                    .also { client = it }
    }
}
