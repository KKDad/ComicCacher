---
paths:
  - "**/*.java"
---

# Java Standards

For every backend module. Each module's `CLAUDE.md` adds its own rules, which win where they differ.

## Import Standards
- **Never use star/wildcard imports** (e.g., `import com.package.*` or `import static ...*`).
- **Import Collapse:** Set "Class count to use import on demand" and "Names count" to **999**.
- **Import Order (alphabetical within groups):**
  1. Static imports (no wildcards)
  2. `com.*`
  3. `org.*`
  4. `java.*`
  5. `javax.*` / `jakarta.*`
  6. All other imports

## Formatting & Layout
- **Line Length:** Hard wrap at **190 characters**.
- **Chained Method Calls:** Always wrap on the dot (`.`).
- **Binary Operations:** Wrap if long; operator (`&&`, `||`, `+`) must be first character on the new line.
- **Control Statements:** Braces `{}` mandatory for all `if`, `else`, `for`, `while`. No single-line statements.
- **Spacing:** 2 blank lines around class definitions. No blank lines before first import. Up to 3 blank lines inside methods.
- **Indentation:** 4 spaces (`.editorconfig`).

## Enum Standards
- **Naming:** Singular form (e.g., `ComicType`). Values in `ALL_CAPS` with `ADJECTIVE_NOUN` order.
- **Layout:** Alphabetical entries, each on its own line. Methods and constructors after the final value.
- **Logic:** Implement `toString()` for values displayed in GQL schema or UI.

## Javadoc & Comments
- Document all **public** classes, interfaces, and methods.
- **Do not** document variables or fields. **Do not** use `@return` or `@param` tags.
- Use `{@inheritDoc}` for overridden methods. Use `//` for internal notes.

## Java & Collections Style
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

## JSON Serialization
- **Gson is the standard for persisted/domain JSON** — anything written to NFS or read back through `GsonUtils`. Do not use Jackson annotations (`@JsonProperty`, `@JsonFormat`, `@JsonIgnore`) on these DTOs.
- **Jackson is allowed at Spring framework boundaries only:** actuator endpoints and REST response bodies, which Spring serializes via its built-in `ObjectMapper`; using Gson there fights the framework.
- Records need no adapter: Gson 2.10+ handles them natively.
- Use `@SerializedName` if JSON key differs from Java field name.
- Use `@Qualifier("gsonWithLocalDate")` bean for date-time serialization. Prefer `OffsetDateTimeAdapter` for new code (`LocalDateTimeAdapter` remains for read-back compatibility with legacy JSON files).

## Lombok Usage
- `@ToString(onlyExplicitlyIncluded = true)` with `@ToString.Include` on identifier/logging fields.
- Never include sensitive NFS paths or user data in `toString` output.
- Prefer `@Builder` for complex engine-level objects that are not Records.

## Ordering Standards
Alphabetical ordering required for: enum entries, import statements, class members (Constants > Fields > Constructors > Methods), properties in `.yml`/`.properties` files.

## Quality Enforcement
- Run `./gradlew clean checkstyleMain checkstyleTest checkstyleIntegration` before every commit, for the whole project rather than one module.
- Zero new warnings in any PR. Clean up legacy warnings when modifying a file.
