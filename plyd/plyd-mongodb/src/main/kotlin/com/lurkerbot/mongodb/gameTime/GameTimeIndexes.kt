package com.lurkerbot.mongodb.gameTime

import com.lurkerbot.mongodb.DATABASE
import com.mongodb.MongoException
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
 * Creates the indexes that `game_time` doesn't have yet, and waits until they are built. The
 * collection can be read and written meanwhile.
 *
 * Queries give the same results without an index, only slower. So if one can't be created, for
 * example because it was made by hand under another name, that is logged and nothing fails.
 */
fun createGameTimeIndexes(mongoClient: MongoClient) {
    val collection = mongoClient.getDatabase(DATABASE).getCollection<Document>("game_time")

    gameTimeIndexes.forEach { index ->
        try {
            collection.createIndex(index)
        } catch (ex: MongoException) {
            logger.error(ex) { "Couldn't create the game_time index ${index.toBsonDocument()}" }
        }
    }
    logger.info { "Finished checking the game_time indexes" }
}
