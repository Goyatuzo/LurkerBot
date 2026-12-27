package com.lurkerbot.mongodb.gameTime

import com.lurkerbot.core.gameTime.TimeRecord
import com.lurkerbot.core.gameTime.TimerRepository
import com.lurkerbot.core.response.GameTimeDetailedSum
import com.lurkerbot.core.response.GameTimeSum
import com.lurkerbot.mongodb.DATABASE
import com.lurkerbot.mongodb.text
import com.lurkerbot.mongodb.textOrNull
import com.lurkerbot.mongodb.time
import com.mongodb.client.model.Accumulators.first
import com.mongodb.client.model.Accumulators.sum
import com.mongodb.client.model.Aggregates.group
import com.mongodb.client.model.Aggregates.limit
import com.mongodb.client.model.Aggregates.match
import com.mongodb.client.model.Aggregates.project
import com.mongodb.client.model.Aggregates.sort
import com.mongodb.client.model.Filters.and
import com.mongodb.client.model.Filters.eq
import com.mongodb.client.model.Filters.gte
import com.mongodb.client.model.Projections.computed
import com.mongodb.client.model.Projections.excludeId
import com.mongodb.client.model.Projections.fields
import com.mongodb.client.model.Projections.include
import com.mongodb.client.model.Sorts.descending
import com.mongodb.kotlin.client.MongoClient
import com.mongodb.kotlin.client.MongoCollection
import io.github.oshai.kotlinlogging.KotlinLogging
import java.time.LocalDateTime
import kotlinx.datetime.toKotlinLocalDateTime
import org.bson.Document

class MongoTimerRepository(private val mongoClient: MongoClient) : TimerRepository {
    private val logger = KotlinLogging.logger {}

    private fun getCollection(): MongoCollection<Document> =
        mongoClient.getDatabase(DATABASE).getCollection<Document>("game_time")

    override fun saveTimeRecord(record: TimeRecord) {
        val collection = getCollection()

        collection.insertOne(record.toDocument())
        logger.debug { "Inserted: $record" }
    }

    override fun getSummedTimeRecordsFor(userId: String, from: LocalDateTime): List<GameTimeSum> =
        getCollection()
            .aggregate<Document>(
                listOf(
                    match(and(eq("userId", userId), gte("sessionEnd", from))),
                    group("\$gameName", sum("time", hoursPlayed), first("date", "\$sessionEnd")),
                    sort(descending("time")),
                    project(fields(computed("gameName", "\$_id"), include("date", "time"))),
                ),
            )
            .toList()
            .map { it.toGameTimeSum() }

    override fun getGroupedTimeRecordsByDate(from: LocalDateTime): List<GameTimeSum> {
        val dateFormat = "%Y-%m-%d"
        val day = Document("format", dateFormat).append("date", "\$sessionEnd")
        val startOfDay = Document("format", dateFormat).append("dateString", "\$_id.sessionEnd")

        return getCollection()
            .aggregate<Document>(
                listOf(
                    match(gte("sessionEnd", from)),
                    group(
                        Document("gameName", "\$gameName")
                            .append("sessionEnd", Document("\$dateToString", day)),
                        sum("time", hoursPlayed),
                    ),
                    sort(descending("time")),
                    project(
                        fields(
                            computed("gameName", "\$_id.gameName"),
                            computed("date", Document("\$dateFromString", startOfDay)),
                            include("time"),
                            excludeId(),
                        ),
                    ),
                ),
            )
            .toList()
            .map { it.toGameTimeSum() }
    }

    override fun getSummedGameTimeRecordsFor(
        userId: String,
        gameName: String,
        from: LocalDateTime,
    ): List<GameTimeDetailedSum> =
        getCollection()
            .aggregate<Document>(
                listOf(
                    match(
                        and(
                            eq("userId", userId),
                            eq("gameName", gameName),
                            gte("sessionEnd", from),
                        ),
                    ),
                    group(
                        Document("gameDetail", "\$gameDetail")
                            .append("gameState", "\$gameState")
                            .append("smallAssetText", "\$smallAssetText")
                            .append("largeAssetText", "\$largeAssetText"),
                        sum("time", hoursPlayed),
                    ),
                    sort(descending("time")),
                    project(
                        fields(
                            computed("detail", "\$_id.gameDetail"),
                            computed("state", "\$_id.gameState"),
                            computed("smallAsset", "\$_id.smallAssetText"),
                            computed("largeAsset", "\$_id.largeAssetText"),
                            include("time"),
                        ),
                    ),
                ),
            )
            .toList()
            .map { it.toGameTimeDetailedSum() }

    override fun mostRecentEntries(userId: String, count: Int): List<TimeRecord> =
        getCollection()
            .aggregate<Document>(
                listOf(
                    match(eq("userId", userId)),
                    sort(descending("sessionEnd")),
                    limit(count),
                ),
            )
            .toList()
            .map { it.toTimeRecord() }
}

/** Subtracting dates gives milliseconds. */
private val hoursPlayed =
    Document(
        "\$divide",
        listOf(Document("\$subtract", listOf("\$sessionEnd", "\$sessionBegin")), 3600000),
    )

private fun TimeRecord.toDocument(): Document =
    Document()
        .append("sessionBegin", sessionBegin)
        .append("sessionEnd", sessionEnd)
        .append("gameName", gameName)
        .append("userId", userId)
        .append("gameDetail", gameDetail)
        .append("gameState", gameState)
        .append("largeAssetText", largeAssetText)
        .append("smallAssetText", smallAssetText)

private fun Document.toTimeRecord() =
    TimeRecord(
        sessionBegin = time("sessionBegin"),
        sessionEnd = time("sessionEnd"),
        gameName = text("gameName"),
        userId = text("userId"),
        gameDetail = textOrNull("gameDetail"),
        gameState = textOrNull("gameState"),
        largeAssetText = textOrNull("largeAssetText"),
        smallAssetText = textOrNull("smallAssetText"),
    )

private fun Document.toGameTimeSum() =
    GameTimeSum(
        gameName = text("gameName"),
        date = time("date").toKotlinLocalDateTime(),
        time = hours(),
    )

private fun Document.toGameTimeDetailedSum() =
    GameTimeDetailedSum(
        time = hours(),
        state = textOrNull("state"),
        detail = textOrNull("detail"),
        smallAsset = textOrNull("smallAsset"),
        largeAsset = textOrNull("largeAsset"),
    )

/** MongoDB returns an integer, not a double, when there was nothing to add up. */
private fun Document.hours(): Double = (this["time"] as Number).toDouble()
