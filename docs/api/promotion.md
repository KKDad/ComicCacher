# Promotion

Prod's `PromoteFromDevJob` copies the strips dev already downloaded (see [Batch Jobs](../design/batch-jobs.md#promotefromdevjob)). Dev serves them over REST endpoints, and prod reads them. Another endpoint lists dev's complete full archives, which the same job copies. This is a machine-to-machine interface, so it uses REST with a shared token rather than GraphQL and JWTs.

## Authentication

Every request carries the shared secret in an `X-Promotion-Token` header. `PromotionTokenFilter` compares it in constant time and grants the `PROMOTION` authority, which `SecurityConfig` requires for `/api/v1/promotion/**`.

| Request | Response |
|---|---|
| The right token, on an instance with `comics.promotion.serve=true` | 200 |
| No token, a wrong one, or `serve=false` (prod, and the default) | 401 |
| A user's JWT without the token | 403 |

The token is never logged. A wrong token logs one WARN line.

## Endpoints

### `GET /api/v1/promotion/manifest`

| Parameter | Required | Meaning |
|---|---|---|
| `from`, `to` | yes | Inclusive date range (`yyyy-MM-dd`), at most `comics.promotion.max-days` (7) days |
| `source` | no | Only this source |
| `sourceIdentifier` | no | Only this comic (together with `source`) |

The response lists every comic with a strip in the range, including comics that are disabled on dev. Comics are identified by source and source identifier, because each instance numbers its comics separately. The JSON is written with Gson:

```json
{
  "from": "2026-10-01",
  "to": "2026-10-01",
  "comics": [
    { "source": "gocomics", "sourceIdentifier": "garfield", "name": "Garfield", "dates": ["2026-10-01"] }
  ]
}
```

A reversed or too-long range gets a 400 with the reason as plain text.

### `GET /api/v1/promotion/archives`

Every comic whose [full archive](../design/batch-jobs.md#archivebackfilljob) is wanted on dev. A complete one lists every strip dev has, however old: the date limit is only for the manifest.

```json
{
  "archives": [
    {
      "source": "xkcd", "sourceIdentifier": "xkcd", "name": "xkcd", "complete": true,
      "start": "1", "through": "3150", "dates": ["2006-01-01"], "stripNumbers": [1]
    },
    { "source": "kevinandkell", "sourceIdentifier": "kevinandkell", "name": "Kevin and Kell", "complete": false, "dates": [], "stripNumbers": [] }
  ]
}
```

- `start` and `through` are strip numbers for a numbered comic, and dates for a daily one
- `stripNumbers` holds all the numbers stored, only for a numbered comic. Stored strips don't know their own number, so prod copies by date and adds the numbers once every strip is there

### `GET /api/v1/promotion/strips/{source}/{sourceIdentifier}/{date}`

Returns the strip's image bytes with its content type. When the strip has a transcript or alt text, they're sent URL-encoded in `X-Transcript` and `X-Alt-Text` headers. The response is 404 when there's no such comic or strip. Unlike `/api/v1/comics/{id}/strip/{date}`, this endpoint serves disabled comics too and doesn't count toward access metrics.

When the strip has several images, `X-Image-Count` says how many, and the rest come from the next endpoint.

### `GET /api/v1/promotion/strips/{source}/{sourceIdentifier}/{date}/{number}`

One of a strip's images after the first: `number` starts at 2. Its alt text is in `X-Alt-Text`. The response is 404 when there's no such image.

## Configuration

| Property | Dev | Prod | Meaning |
|---|---|---|---|
| `comics.promotion.token` | shared | shared | From `COMICS_PROMOTION_TOKEN` |
| `comics.promotion.serve` | `true` | `false` | Answer the endpoints |
| `comics.promotion.source-url` | empty | `http://comics-api-dev:8888` | Where `PromoteFromDevJob` reads from |
| `comics.promotion.max-days` | 7 | 7 | The longest range the manifest covers |
| `batch.promote-from-dev.archive-max-per-run` | - | 5000 | Archive strips copied per run |

On the Docker host, `utils/remote/run.sh` creates the token file `comics-promotion.env` beside both deploy directories (`/root/comics-promotion.env`) the first time either environment deploys. Both compose files load it as an optional `env_file`. A container picks up a new or changed token only when it is next recreated. Until both are, prod's runs fail with a "rejected the promotion token" WARN.

## Deploying

Deploy dev before prod. A dev without the `archives` endpoint makes prod log one WARN and copy no archives; the rest of the job works as before.
