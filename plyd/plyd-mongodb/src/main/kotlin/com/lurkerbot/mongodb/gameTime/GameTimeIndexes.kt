package com.lurkerbot.mongodb.gameTime

import com.lurkerbot.mongodb.DATABASE
import com.mongodb.MongoCommandException
import com.mongodb.client.model.Indexes.ascending
import com.mongodb.client.model.Indexes.compoundIndex
import com.mongodb.client.model.Indexes.descending
import com.mongodb.kotlin.client.MongoClient
import io.github.oshai.kotlinlogging.KotlinLogging
import org.bson.Document

private val logger = KotlinLogging.logger {}

private val gameTimeIndexes =
    listOf(
        // One user's totals and latest sessions. LurkerSite's user pages and feed use it too.
        compoundIndex(ascending("userId"), descending("sessionEnd")),
        // Statistics for all users over a period, here and in LurkerSite.
        ascending("sessionEnd"),
        // LurkerSite's yearly statistics for one game. Nothing in this project needs it.
        ascending("gameName", "sessionEnd"),
    )

/**
 * Creates the indexes that `game_time` doesn't have yet, and waits until they are built.
 *
 * Queries give the same results without them, only slower. So if MongoDB refuses one, for example
 * because the same index was made by hand under another name, that is logged and nothing fails.
 */
fun createGameTimeIndexes(mongoClient: MongoClient) {
    val collection = mongoClient.getDatabase(DATABASE).getCollection<Document>("game_time")

    logger.info { "Creating any missing game_time indexes" }
    gameTimeIndexes.forEach { index ->
        try {
            collection.createIndex(index)
        } catch (ex: MongoCommandException) {
            logger.warn(ex) { "Couldn't create the game_time index ${index.toBsonDocument()}" }
        }
    }
}
