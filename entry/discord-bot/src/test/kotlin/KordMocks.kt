package com.lurkerbot

import dev.kord.common.entity.ActivityType
import dev.kord.common.entity.Snowflake
import dev.kord.core.entity.Activity
import dev.kord.core.entity.User
import io.mockk.coEvery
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

fun mockUser(
    userId: String,
    username: String = "user",
    discriminator: String = "0001",
    isBot: Boolean = false,
): User {
    val mocked = mockk<User>()
    every { mocked.id } returns Snowflake(userId)
    every { mocked.username } returns username
    every { mocked.discriminator } returns discriminator
    every { mocked.isBot } returns isBot
    coEvery { mocked.asUserOrNull() } returns mocked

    return mocked
}
