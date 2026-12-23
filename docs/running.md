# Build and Run

ComicCacher is two programs: the API (`comic-api`, port 8888) and the Comics Hub web app (`comic-hub`, port 8080 in a container, 3000 in development). All data is files in one folder, so there is no database to set up.

## In Containers

Building needs Java 25 and Docker. From the repo root, with a version of your choice:

```bash
./gradlew :comic-api:bootJar -PbuildVersion=1.0.0
docker build --build-arg VERSION=1.0.0 -t comic-api:1.0.0 comic-api
docker build --build-arg VERSION=1.0.0 -t comic-ui:1.0.0 comic-hub
```

Then run both with Docker Compose:

```yaml
services:
  comics-api:            # the web app's image looks for the API under this name
    image: comic-api:1.0.0
    restart: unless-stopped
    volumes:
      - ./comics:/comics
    environment:
      COMICS_CACHE_LOCATION: /comics
      JWT_SECRET: ${JWT_SECRET:?set it to at least 32 random characters}

  comics-ui:
    image: comic-ui:1.0.0
    restart: unless-stopped
    ports:
      - 8080:8080
```

- **Data folder:** `./comics` holds everything, so back it up. It can start empty, and can be an NFS mount. The API runs as user 1001, which needs write access.
- **`JWT_SECRET`** signs login tokens. The API doesn't start without one. Generate it once with `openssl rand -hex 32` and keep it, for example in an `.env` file beside the compose file: a new one signs everyone out.
- **HTTPS:** put the web app behind a reverse proxy with HTTPS. Its login cookies are marked secure, so browsers drop them over plain HTTP, except on `localhost`.
- **API address:** it is fixed when the web app's image is built. To use another, add `--build-arg NEXT_PUBLIC_GRAPHQL_ENDPOINT=http://<host>:8888/graphql` to its build.

[`utils/prod/docker-compose.yml`](../utils/prod/docker-compose.yml) is the author's own setup, with NFS storage and its own batch schedule.

## From Source

You need Java 25 and Node.js 24. Start the API, which listens on http://localhost:8888:

```bash
./gradlew :comic-api:bootRun
```

It keeps its data in `comics` in your home folder unless `COMICS_CACHE_LOCATION` is set, and makes up a new `JWT_SECRET` for each run unless you set one.

In another terminal, start Comics Hub on http://localhost:3000:

```bash
cd comic-hub
npm install
NEXT_PUBLIC_GRAPHQL_ENDPOINT=http://localhost:8888/graphql npm run dev
```

## First Run

1. Open Comics Hub and register an account.
2. Make it an admin. Stop the API, change the account's `roles` in `users.json` in the data folder from `["USER"]` to `["ADMIN"]`, and start it again.
3. Open **Sources** and turn on the comics you want. See [Supported Sources](sources.md).

New strips are downloaded every morning, and older ones are filled in through the day.

## Settings

Every setting is listed with comments in [`application.properties`](../comic-api/src/main/resources/application.properties). To change one in a container, set it as an environment variable: upper case, with dots as underscores and dashes removed. The ones you are most likely to want:

| Variable | Default | Description |
|----------|---------|-------------|
| `BATCH_TIMEZONE` | `America/Toronto` | Time zone for the schedules, and for what "today" is |
| `BATCH_COMICDOWNLOAD_CRON` | `0 0 6 * * ?` | When the daily download runs |
| `MAIL_HOST` and others | none | Mail server for password resets. See [Password Reset Email](api/auth.md#password-reset-email) |
