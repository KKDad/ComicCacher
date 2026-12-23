# comic-api Coding Standards

The shared Java standards are in [java.md](../.claude/rules/java.md), which loads with any `.java` file.

## Documentation & Storage
- **Source of Truth:** All comic metadata resides in JSON files on the NFS filesystem. Treat the filesystem as a "Read-Through Cache." See [storage/overview.md](../docs/storage/overview.md) and [storage/comic-data.md](../docs/storage/comic-data.md) for schema.
- **No Database:** Do not implement JPA, Hibernate, or any relational database logic.
- **NFS I/O Safety:** Use `java.nio.file.Path` over `java.io.File`.
- **Atomic Writes:** When updating JSON metadata, use a "write-to-temp-then-move" pattern to prevent corruption on NFS during network hiccups.
- **Hybrid API:**
  - **GraphQL** for all metadata queries and mutations.
  - **REST** exclusively for binary data streaming (e.g., serving `.jpg` or `.webp` pages).

## GraphQL Implementation
- **Schema-First:** Update the `.graphql` schema (`src/main/resources/graphql/`) before modifying Resolvers. Schema that only some environments load (e.g. the dev-only `devToken` mutation in `graphql-dev/`) lives outside that folder and is added by a conditional `GraphQlSourceBuilderCustomizer`.
- **Cursor-based Pagination:** Relay-style (`edges`/`node`) for all comic lists. No offset-based pagination.
- **N+1 Prevention:** Use `DataLoader` for all nested metadata lookups from JSON files.
- **Scalars:** Custom scalars `Date`, `DateTime` and `JSON`.
- **Mutations:** Return a "Payload" object containing the updated object and a list of user-friendly errors.
- **Binary Data:** GQL handles metadata only. Binary streams (strip and avatar images) stay on REST in `ComicController`, returned as `ResponseEntity<byte[]>`.
- **Authorization:** Three roles ranked `ADMIN > OPERATOR > USER` (`RoleHierarchy` in `SecurityConfig`): `USER` (default), `OPERATOR` (read-only operations: metrics, retrieval status, batch jobs, sources), `ADMIN` (full access). Nothing in the app assigns `OPERATOR` (only a hand edit of `users.json`), so in practice admins are the only operators. Gate read-only operational endpoints on `OPERATOR`, not `ADMIN`.
- **Authorization checks:** `@PreAuthorize` on the resolver method enforces access. The schema directives (`@public`, `@authenticated`, `@hasRole(role: "ROLE")`) are declarations only, with no runtime wiring; keep each one matching its `@PreAuthorize`.

## Integration Tests
- Extend a base class and add no `@TestPropertySource`, `@MockitoBean` or nested `@TestConfiguration` without a reason: each one starts another Spring context. See [the integration test README](src/integration/README.md).

## Further Reading
See [README.md](../docs/README.md) for full API reference, design decisions, and storage specifications.
