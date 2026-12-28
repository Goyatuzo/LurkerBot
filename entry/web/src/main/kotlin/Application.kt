package com.lurkerbot.web

import com.lurkerbot.dependencies.PlydDependencies
import com.lurkerbot.web.plugins.configureRouting
import com.lurkerbot.web.plugins.configureSerialization
import com.lurkerbot.web.plugins.configureTemplating
import com.lurkerbot.web.routes.configurePagesResource
import com.lurkerbot.web.routes.configureSiteStatisticsResource
import com.lurkerbot.web.routes.configureUserResource
import io.ktor.server.application.*
import java.time.ZoneId

fun main(args: Array<String>): Unit = io.ktor.server.netty.EngineMain.main(args)

@Suppress(
    "unused",
) // application.conf references the main function. This annotation prevents the IDE
// from marking it
// as unused.
fun Application.module() {
    // Session times are compared with the current time in this zone, so it has to be UTC.
    log.info("Starting the web app. Time zone: ${ZoneId.systemDefault()}")

    configureWebApp(PlydDependencies())
}

/** Everything the web app serves. Separate from [module] so tests can pass their own database. */
fun Application.configureWebApp(dependencies: PlydDependencies) {
    configureRouting()
    configureTemplating()
    configureSerialization()

    configurePagesResource(dependencies.pageService, dependencies.userService)
    configureUserResource(dependencies.gameTimerService, dependencies.userService)
    configureSiteStatisticsResource(dependencies.timeSummaryService)
}
