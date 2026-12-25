# lib/test-common

Shared test utility library providing test data loading and specialized helpers for
Swing and security testing. Used as a `testImplementation` dependency by most modules
in the project.

## Package Layout

| Package | Purpose |
|---------|---------|
| `org.triplea.test.common` | Core utilities — JSON serialization, test data file reading, stream conversion, temporal assertions |
| `org.triplea.test.common.security` | RSA key pair loading for security tests |
| `org.triplea.test.common.swing` | Swing test helpers — headless detection and component lookup |

## Key Classes

### Custom Assertions

- **`IsInstant`** — builds a `java.time.Instant` from UTC components, for
  `assertThat(instant).isEqualTo(isInstant(2024, 1, 15, 10, 30, 0))`.

### Test Data and I/O

- **`TestDataFileReader`** — reads test fixture files with fallback path
  resolution: tries project root, walks parent directories, then falls back
  to classpath resources (`src/test/resources`). Throws
  `TestDataFileNotFound` if all lookups fail.
- **`StringToInputStream`** — converts a `String` to an `InputStream` for
  testing I/O-consuming code.
- **`JsonUtil`** — Jackson-based `toJson(Object)` with `JavaTimeModule`
  registered for `Instant` serialization. Excludes null values.

### Security

- **`TestSecurityUtils`** — loads RSA key pairs from classpath resources.
  Key files follow the naming convention `{ClassName}-public.key` /
  `{ClassName}-private.key`. Bundled test keys are in
  `src/main/resources/`.

### Swing Testing

- **`DisabledInHeadlessGraphicsEnvironment`** — JUnit 5
  `ExecutionCondition` that disables tests when `GraphicsEnvironment.isHeadless()`
  is true. Apply with `@ExtendWith(DisabledInHeadlessGraphicsEnvironment.class)`.
- **`SwingComponentWrapper`** — wraps a Swing `Component` and provides
  recursive depth-first child lookup by name (`findChildByName`), with
  typed casting and assertion helpers (`assertHasComponentByName`).

## Conventions

- **Lombok `@UtilityClass`** on all stateless helper classes (`JsonUtil`,
  `StringToInputStream`, `TestSecurityUtils`, `IsInstant`).
- **Published as `main` source** — despite being test utilities, sources
  live under `src/main/java` so consuming modules can declare this as a
  `testImplementation` dependency.

## Consuming Modules

This library is a `testImplementation` dependency in: `game-core`,
`game-headed`, `game-relay-server`, `smoke-testing`, `lobby-client`,
`swing-lib`, `java-extras`, `feign-common`, and `websocket-server`.
Additionally, `swing-lib-test-support` has it as an `implementation`
dependency.

## Build

Dependencies: JUnit 5 API and Jackson Datatype JSR-310.
No transitive runtime dependencies — this module is test-only.
