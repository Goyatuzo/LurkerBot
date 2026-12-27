# LurkerBot

A bot for Discord that keeps track of gametime of everyone in the server. Add the bot by clicking
https://discordapp.com/oauth2/authorize?client_id=193907867483504642&scope=bot&permissions=0

and adding it to the server of your choice.

If you want to run your own version, you must create a new application on the Discord API, and use the above link except you replace the client_id with the client_id specified on your application.

## Running it with Docker

This starts MongoDB, the bot and the web app. It needs Docker with Compose 2 or later.

1. Create an application on the [Discord developer portal](https://discord.com/developers/applications), turn on its Presence intent, and add its bot to a server.
2. Copy the example settings, and put the bot's token in `.env` as `LURKER_BOT_DEV_TOKEN`:

   ```sh
   cp -n .env.example .env
   ```

3. Start everything:

   ```sh
   docker compose up -d --build
   docker compose logs -f
   ```

The web app is at http://localhost:8080. Set `PORT` in `.env` to use another port.

**Never use the production bot's token locally.** Each time the bot starts, it deletes all of the application's slash commands, including the ones people are using, and registers its own.

To run only the database, for example while working on the code, use `docker compose up -d mongodb`. It doesn't need a token. The data is kept in `mongo-volume`.
