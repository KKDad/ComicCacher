# comic-api Coding Standards

## 1. Documentation & Storage
- **Source of Truth:** All comic metadata resides in JSON files on the NFS filesystem. Treat the filesystem as a "Read-Through Cache." See [@~/docs/storage/overview.md](../docs/storage/overview.md) and [@~/docs/storage/comic-data.md](../docs/storage/comic-data.md) for schema.
- **No Database:** Do not implement JPA, Hibernate, or any relational database logic.
- **NFS I/O Safety:** Use `java.nio.file.Path` over `java.io.File`.
- **Atomic Writes:** When updating JSON metadata, use a "write-to-temp-then-move" pattern to prevent corruption on NFS during network hiccups.
- **Hybrid API:**
  - **GraphQL** for all metadata queries and mutations.
  - **REST** exclusively for binary data streaming (e.g., serving `.jpg` or `.webp` pages).

## 2. Import Standards
- **Never use star/wildcard imports** (e.g., `import com.package.*` or `import static ...*`).
- **Import Collapse:** Set "Class count to use import on demand" and "Names count" to **999**.
- **Import Order (alphabetical within groups):**
  1. Static imports (no wildcards)
  2. `com.*`
  3. `org.*`
  4. `java.*`
  5. `javax.*` / `jakarta.*`
  6. All other imports

## 3. Formatting & Layout
- **Line Length:** Hard wrap at **190 characters**.
- **Chained Method Calls:** Always wrap on the dot (`.`).
- **Binary Operations:** Wrap if long; operator (`&&`, `||`, `+`) must be first character on the new line.
- **Control Statements:** Braces `{}` mandatory for all `if`, `else`, `for`, `while`. No single-line statements.
- **Spacing:** 2 blank lines around class definitions. No blank lines before first import. Up to 3 blank lines inside methods.
- **Indentation:** 4 spaces (`.editorconfig`).

## 4. Enum Standards
- **Naming:** Singular form (e.g., `ComicType`). Values in `ALL_CAPS` with `ADJECTIVE_NOUN` order.
- **Layout:** Alphabetical entries, each on its own line. Methods and constructors after the final value.
- **Logic:** Implement `toString()` for values displayed in GQL schema or UI.

## 5. Javadoc & Comments
- Document all **public** classes, interfaces, and methods.
- **Do not** document variables or fields. **Do not** use `@return` or `@param` tags.
- Use `{@inheritDoc}` for overridden methods. Use `//` for internal notes.

## 6. Java & Collections Style
- **DTO standard:** Use Lombok (`@Builder`, `@Getter`, `@Setter`, `@AllArgsConstructor`, `@NoArgsConstructor`) for mutable DTOs and for JSON metadata persisted with Gson. Records are fine for immutable values, keys, results and GraphQL inputs/views (see Modern Java below).
- Use `Map.of()`, `List.of()`, `Set.of()` for small/fixed collections.
- Use `new ArrayList<>(List.of(...))` if the collection must be modifiable.
- Prefer `.computeIfAbsent()` over `containsKey()` + `put()`.

### Modern Java (25)
- Prefer pattern-matching `switch` (type patterns, record patterns, `case null`) over `instanceof` chains, and arrow cases over `break`-style switches.
- Use `sealed` interfaces for closed hierarchies (e.g. `BackfillTask`), unless tests need to mock the type (Mockito cannot mock sealed types).
- Use `_` for intentionally unused variables: ignored exceptions, lambda parameters, record-pattern components, `try (var _ = MDC.putCloseable(...))`.
- Use `getFirst()` / `getLast()` instead of `get(0)` / `get(size() - 1)`.
- `var` is fine where the type is obvious from the right-hand side.
- Records are allowed for immutable value, key and result types. Gson (2.10+) serializes records natively; keep mutable or Gson-persisted DTOs on Lombok.

## 7. GraphQL Implementation
- **Schema-First:** Update the `.graphql` schema (`src/main/resources/graphql/`) before modifying Resolvers. Schema that only some environments load (e.g. the dev-only `devToken` mutation in `graphql-dev/`) lives outside that folder and is added by a conditional `GraphQlSourceBuilderCustomizer`.
- **Cursor-based Pagination:** Relay-style (`edges`/`node`) for all comic lists. No offset-based pagination.
- **N+1 Prevention:** Use `DataLoader` for all nested metadata lookups from JSON files.
- **Scalars:** Custom scalars `Date`, `DateTime` and `JSON`.
- **Mutations:** Return a "Payload" object containing the updated object and a list of user-friendly errors.
- **Binary Data:** GQL handles metadata only. Binary streams (strip and avatar images) stay on REST in `ComicController`, returned as `ResponseEntity<byte[]>`.
- **Authorization:** Three roles ranked `ADMIN > OPERATOR > USER` (`RoleHierarchy` in `SecurityConfig`): `USER` (default), `OPERATOR` (read-only operations: metrics, retrieval status, batch jobs, sources), `ADMIN` (full access). Nothing in the app assigns `OPERATOR` (only a hand edit of `users.json`), so in practice admins are the only operators. Gate read-only operational endpoints on `OPERATOR`, not `ADMIN`.
- **Authorization checks:** `@PreAuthorize` on the resolver method enforces access. The schema directives (`@public`, `@authenticated`, `@hasRole(role: "ROLE")`) are declarations only, with no runtime wiring; keep each one matching its `@PreAuthorize`.

## 8. JSON Serialization
- **Gson is the standard for persisted/domain JSON** — anything written to NFS or read back through `GsonUtils`. Do not use Jackson annotations (`@JsonProperty`, `@JsonFormat`, `@JsonIgnore`) on these DTOs.
- **Jackson is allowed at Spring framework boundaries only:** actuator endpoints (health/info DTOs) and the generic REST response wrapper (`ApiResponse`). Spring serializes these via its built-in `ObjectMapper`; using Gson there fights the framework.
- Records need no adapter: Gson 2.10+ handles them natively.
- Use `@SerializedName` if JSON key differs from Java field name.
- Use `@Qualifier("gsonWithLocalDate")` bean for date-time serialization. Prefer `OffsetDateTimeAdapter` for new code (`LocalDateTimeAdapter` remains for read-back compatibility with legacy JSON files).

## 9. Lombok Usage
- `@ToString(onlyExplicitlyIncluded = true)` with `@ToString.Include` on identifier/logging fields.
- Never include sensitive NFS paths or user data in `toString` output.
- Prefer `@Builder` for complex engine-level objects that are not Records.

## 10. Ordering Standards
Alphabetical ordering required for: enum entries, import statements, class members (Constants > Fields > Constructors > Methods), properties in `.yml`/`.properties` files.

## 11. Quality Enforcement
- Run `./gradlew clean checkstyleMain` before every commit.
- Use `./gradlew rewriteRun` for trivial auto-fixes (imports, spacing, formatting).
- Zero new warnings in any PR. Clean up legacy warnings when modifying a file.

## 12. Integration Tests
- Extend a base class and add no `@TestPropertySource`, `@MockitoBean` or nested `@TestConfiguration` without a reason: each one starts another Spring context. See [the integration test README](src/integration/README.md).

## 13. Further Reading
See [@~/docs/README.md](../docs/README.md) for full API reference, design decisions, and storage specifications.
