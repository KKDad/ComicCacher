# Integration Tests

Spring Boot integration tests for comic-api, run with the `com.coditory.integration-test` Gradle plugin. Test classes end in `IT` and live under `src/integration/java`.

## Running

```bash
./gradlew :comic-api:integrationTest    # integration tests only
./gradlew clean testAll                 # unit + integration tests with coverage checks
```

`integrationTest` runs the `integration` task, where the tests are. Each base class picks its Spring profile with `@ActiveProfiles`. The integration resources (`src/integration/resources`) come before `src/main/resources` on the classpath, so `application-integration.properties` and `logback-test.xml` override the main ones.

## Base Classes

| Class | Use for |
|-------|---------|
| `AbstractSpringIntegrationTest` | Parent of the two below: the shared context, fixture files and state reset |
| `AbstractIntegrationTest` | Full application on a random port with `MockMvc`, `integration` profile |
| `AbstractHttpGraphQlIntegrationTest` | GraphQL resolver tests over HTTP (`*ResolverIT`) |
| `batch.AbstractBatchJobIntegrationTest` | Spring Batch job tests with the `batch-integration` profile and generated test images |

## Keep One Context

Spring starts a new context for each distinct test configuration. Put properties in `application-integration.properties` or `application-batch-integration.properties`, and test beans in `IntegrationTestConfig`. `@TestPropertySource`, `@MockitoBean` and nested `@TestConfiguration` each start another context.

## Live-Network Tests

None: every IT runs against local fixtures.
