# Configuration Files

Three JSON files define the application's persistent configuration, all configurable via `CacheProperties` (prefix `comics.cache`).

## File Inventory

| File | Purpose | Property | Default | Responsible Class |
|:---|:---|:---|:---|:---|
| `comics.json` | Comic registry/metadata | `comics.cache.config` | `comics.json` | `ApplicationConfigurationFacade` |
| `users.json` | User accounts | `comics.cache.usersConfig` | `users.json` | `UserService` via `ConfigurationFacade` |
| `preferences.json` | User preferences | `comics.cache.preferencesConfig` | `preferences.json` | `ApplicationConfigurationFacade` |

All three files are resolved relative to `comics.cache.location` by `ApplicationConfigurationFacade.getConfigFile()`.

---

## 1. comics.json (Comic Registry)

The authoritative registry of all known comics and their metadata. Keyed by comic ID (integer). Loaded once and cached in memory by `ApplicationConfigurationFacade`.

**DTO:** `ComicConfig` wrapping `Map<Integer, Comic>` (`comic-common`)

```json
{
  "items": {
    "42": {
      "id": 42,
      "name": "Calvin and Hobbes",
      "author": "Bill Watterson",
      "oldest": "1985-11-18",
      "newest": "2025-03-15",
      "enabled": true,
      "description": "String (nullable)",
      "avatarAvailable": true,
      "source": "gocomics",
      "sourceIdentifier": "calvinandhobbes",
      "publicationDays": ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY"],
      "active": false
    }
  }
}
```

### Field Reference

| Field | Type | Default | Description |
|:---|:---|:---|:---|
| `id` | `int` | -- | Unique comic identifier |
| `name` | `String` | -- | Display name |
| `author` | `String` | `null` | Author/artist name |
| `oldest` | `LocalDate` | `null` | Oldest cached strip date |
| `newest` | `LocalDate` | `null` | Newest cached strip date |
| `enabled` | `boolean` | `true` | Whether readers see the comic (the Sources page's Visible switch); hidden comics are admin-only |
| `description` | `String` | `null` | Comic description |
| `avatarAvailable` | `boolean` | `false` | Whether avatar.png exists |
| `source` | `String` | `null` | Source provider identifier |
| `sourceIdentifier` | `String` | `null` | Provider-specific comic slug |
| `publicationDays` | `List<DayOfWeek>` | `null` | Days comic publishes (null = daily) |
| `active` | `boolean` | `true` | Whether new strips are downloaded (daily download and backfill; the Sources page's Downloading switch) |
| `firstStripNumber` | `Integer` | `null` | First strip number, for numbered comics |
| `lastStripNumber` | `Integer` | `null` | Highest downloaded strip number, for numbered comics |
| `sourceStartDate` | `LocalDate` | `null` | First strip date the source has; backfill never scans before it |
| `fullArchive` | `Boolean` | `null` | Whether its [full archive](../design/batch-jobs.md#archivebackfilljob) is fetched, where the source can serve one (the Sources page's Full archive switch); null follows the source's `full-archive` setting |
| `startSource` | `StartSource` | `null` | Where the start came from: `DETECTED` or `MANUAL` |

New comics get the next free id (the highest id plus one) when they are created through the API.

> **Note:** The `comics` list field on `ComicConfig` is `transient`, so Gson never serializes it. Only the `items` map is persisted.

---

## 2. users.json (User Accounts)

Stores user accounts with hashed passwords. Keyed by username string.

**DTO:** `UserConfig` wrapping `Map<String, User>` (`comic-api`)

```json
{
  "users": {
    "admin": {
      "username": "admin",
      "passwordHash": "$2a$10$...",
      "email": "admin@example.com",
      "displayName": "Admin User",
      "created": "2025-01-15T10:30:00Z",
      "lastLogin": "2025-03-18T08:45:00Z",
      "roles": ["ADMIN"],
      "userToken": "550e8400-e29b-41d4-a716-446655440000",
      "tokensInvalidatedBefore": "2025-03-17T21:02:11Z"
    }
  }
}
```

### Field Reference

| Field | Type | Default | Description |
|:---|:---|:---|:---|
| `username` | `String` | -- | Unique login name (map key) |
| `passwordHash` | `String` | -- | BCrypt-hashed password |
| `email` | `String` | `null` | Email address |
| `displayName` | `String` | `null` | Display name |
| `created` | `OffsetDateTime` | `now()` (UTC) | Account creation timestamp |
| `lastLogin` | `OffsetDateTime` | `null` | Last successful login (UTC) |
| `roles` | `List<String>` | `["USER"]` on registration | Role assignments: `USER`, `OPERATOR`, `ADMIN`. Higher roles include the lower ones, so one is enough. Nothing in the app changes them: stop the API, edit this field, and start it again (an edit while it runs is overwritten at the next save). See [Roles](../api/overview.md#roles) |
| `userToken` | `UUID` | random | Stable user token |
| `tokensInvalidatedBefore` | `OffsetDateTime` | `now()` (UTC) on registration | Tokens issued before it are rejected. Moved to now by logout and by every password change. `null` on older accounts that have done neither |

---

## 3. preferences.json (User Preferences)

Stores per-user favorites and reading history. Keyed by username string.

**DTO:** `PreferenceConfig` wrapping `Map<String, UserPreference>` (`comic-api`)

```json
{
  "preferences": {
    "admin": {
      "username": "admin",
      "favoriteComics": [42, 17, 93],
      "lastReadDates": {
        "42": "2025-03-18",
        "17": "2025-03-15"
      },
      "displaySettings": {
        "theme": "dark",
        "stripWidth": 800
      }
    }
  }
}
```

### Field Reference

| Field | Type | Default | Description |
|:---|:---|:---|:---|
| `username` | `String` | -- | Username (map key) |
| `favoriteComics` | `List<Integer>` | `[]` | List of favorited comic IDs |
| `lastReadDates` | `Map<Integer, LocalDate>` | `{}` | Last read date per comic ID |
| `displaySettings` | `Map<String, Object>` | `{}` | Arbitrary display preferences |

---

## Key Source Files

| File | Module |
|:---|:---|
| `ApplicationConfigurationFacade.java` | `comic-api` |
| `UserService.java` | `comic-api` |
| `CacheProperties.java` | `comic-common` |
| `ComicConfig.java` / `Comic.java` | `comic-common` |
| `UserConfig.java` / `User.java` | `comic-api` |
| `PreferenceConfig.java` / `UserPreference.java` | `comic-api` |
