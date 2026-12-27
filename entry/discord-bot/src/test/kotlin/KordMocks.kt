package com.lurkerbot

import dev.kord.common.entity.ActivityType
import dev.kord.common.entity.Snowflake
import dev.kord.common.entity.optional.Optional
import dev.kord.common.entity.optional.OptionalBoolean
import dev.kord.core.cache.data.UserData
import dev.kord.core.entity.Activity
import dev.kord.core.entity.User
import io.mockk.every
import io.mockk.mockk

fun mockActivity(
    type: ActivityType,
    gameName: String,
    gameDetails: String? = null,
    gameState: String? = null,
    smallTextAsset: String? = null,
    largeTextAsset: String? = null,
): Activity {
    val mockedAssets = mockk<Activity.Assets>()
    every { mockedAssets.smallText } returns smallTextAsset
    every { mockedAssets.largeText } returns largeTextAsset

    val mocked = mockk<Activity>()
    every { mocked.type } returns type
    every { mocked.name } returns gameName
    every { mocked.details } returns gameDetails
    every { mocked.state } returns gameState
    every { mocked.assets } returns mockedAssets

    return mocked
}

/** A real Kord user, so names are worked out the way Kord does it. */
fun testUser(
    userId: String,
    username: String = "user",
    discriminator: String = "0001",
    isBot: Boolean = false,
): User =
    User(
        UserData(
            id = Snowflake(userId),
            username = username,
            discriminator = Optional.Value(discriminator),
            bot = OptionalBoolean.Value(isBot),
        ),
        kord = mockk(relaxed = true),
    )
