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

## Running it in production

Every merge to `main` that passes the tests publishes an image of each app, so the server only downloads them and builds nothing. The bot and the web app are set up separately, each in its own directory, and you can run either one or both. They need Docker with Compose 2 or later, and a MongoDB database, version 4.2 or later, that already exists.

### First setup

1. On GitHub, wait for the first "Publish Images" run to finish, then [choose who can download the images](#once-on-github).
2. On the server, make a directory for the app with its Compose file and settings. For the web app, use `app=web`:

   ```sh
   app=bot
   mkdir -p "lurkerbot-$app" && cd "lurkerbot-$app"
   curl -fsSLO "https://raw.githubusercontent.com/Goyatuzo/LurkerBot/main/production/$app/docker-compose.yml"
   curl -fsSLO "https://raw.githubusercontent.com/Goyatuzo/LurkerBot/main/production/$app/.env.example"
   cp -n .env.example .env
   chmod 600 .env
   ```

3. Fill in `.env`. It holds passwords, so never commit or share it. If the database runs on the same server, see [below](#a-database-on-the-same-server).
4. For the bot, **stop it wherever it runs now.** Two bots with the same token spoil each other's records: sessions get lost or recorded twice. Its application also needs the Presence intent, on the Bot page of the [Discord developer portal](https://discord.com/developers/applications).
5. For the bot, set up the database's indexes with `docker compose run --rm migrate`.
6. Start the app, and check its logs:

   ```sh
   docker compose up -d
   docker compose logs -f
   ```

To run both, go back with `cd ..` and repeat this for the other app. Each app starts again by itself after a crash or a reboot. `docker compose down` in its directory stops it for good, without touching the other one.

**If the bot keeps restarting**, stop it with `docker compose down` and look for the cause in its logs first. Discord limits how often commands can be registered in a day, and the bot registers its own at every start.

### A database on the same server

Inside a container, `localhost` is the container itself, so use `host.docker.internal` in `LURKER_BOT_DB` instead. MongoDB normally listens only on `localhost`, and then the apps can't reach it. In `/etc/mongod.conf`, also let it listen on Docker's own address, usually `172.17.0.1` (`ip addr show docker0` shows it), and restart it:

```yaml
net:
  bindIp: 127.0.0.1,172.17.0.1
```

- **Don't use `0.0.0.0`.** It can open the database to the internet.
- A firewall on the server has to let containers reach port 27017.
- MongoDB has to start after Docker, or that address doesn't exist yet: run `sudo systemctl edit mongod`, and add `[Unit]` and, on the next line, `After=docker.service`.

None of this is needed if MongoDB itself runs in Docker with its port published.

### Updating

In the app's directory:

```sh
docker compose pull && docker compose up -d
```

The old container stops before the new one starts. When the bot restarts, games being played at that moment lose the time before it. `docker image prune --all` deletes the images no container uses.

### Migrating the database

Some versions of the bot come with a change to the database, such as new indexes. Apply it in the bot's directory, after downloading the new image and before starting it:

```sh
docker compose pull && docker compose run --rm migrate && docker compose up -d
```

The old bot keeps recording while the migration runs. It's safe to run when there is nothing to change, so you can use this for every update. If it fails, the old bot is left running, and the log says why. The web app has no migrations of its own.

If Compose says `no such service: migrate`, download `docker-compose.yml` again as in the [first setup](#first-setup).

### Rolling back

Set `LURKERBOT_TAG` in the app's `.env` to the version you want, then run `docker compose pull && docker compose up -d`. Migrations aren't undone. It can be:

- the full SHA of any [commit on `main`](https://github.com/Goyatuzo/LurkerBot/commits/main) that was published
- a release such as `1.2.3`. To make one, tag the newest commit on `main`: `git fetch origin && git tag v1.2.3 origin/main && git push origin v1.2.3`

Set it back to `latest` to get updates again. To see which commit the app is running, use this in its directory:

```sh
docker inspect --format '{{index .Config.Labels "org.opencontainers.image.revision"}}' $(docker compose ps -q)
```

### Running different versions

The web app reads what the bot stores in the database, so the versions only have to match when a change alters the stored data. Then update both, the web app first. Rolling back doesn't undo changes to the data, so before going back past such a change, check that the older version can still read it. If in doubt, run the same version of both.

### Once on GitHub

After the first publish, open the settings of [lurkerbot-bot](https://github.com/users/Goyatuzo/packages/container/lurkerbot-bot/settings) and [lurkerbot-web](https://github.com/users/Goyatuzo/packages/container/lurkerbot-web/settings), and look at the visibility under "Danger Zone". GitHub's documentation contradicts itself on whether a new package starts out private or as public as this repository, so check both.

- **Public**: anyone can download the images, and the server needs no login. A public package can't be made private again.
- **Private**: the server has to log in once. Create a [classic personal access token](https://github.com/settings/tokens/new?scopes=read:packages) with only the `read:packages` scope, run this as the user who runs `docker compose`, and paste the token as the password:

  ```sh
  docker login ghcr.io -u Goyatuzo
  ```

  When the token expires, updates fail until you log in with a new one. The running apps aren't affected. The images aren't fully private either way: anyone signed in to GitHub can download them from a "Publish Images" run for a week. They hold no secrets.
