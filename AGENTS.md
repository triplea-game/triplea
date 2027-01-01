# TripleA

TripleA is an open-source, turn-based strategy game engine inspired by Axis & Allies.
It supports community-created maps, AI opponents, and online multiplayer via a lobby server.
The project has been active since 2002.

## Project Structure

This is a multi-module Gradle (Kotlin DSL) project. Key top-level directories:

| Directory             | Purpose                                                           |
|-----------------------|-------------------------------------------------------------------|
| `game-app/`           | Main application modules (game engine, UI, AI, server)            |
| `http-clients/`       | HTTP client libraries for server communication                    |
| `lib/`                | Shared utility libraries (Swing helpers, websockets, XML parsing) |
| `docs/`               | Project documentation (development, map-making, infrastructure)   |
| `.build/`             | PMD config, Eclipse formatter, and code convention checks         |
| `gradle/build-logic/` | Custom Gradle convention plugins                                  |

Gradle project names are flat (`:game-core`, not `:game-app:game-core`); see `settings.gradle.kts`.
Each module's dependencies are in its `build.gradle.kts`.

### Module Dependency Overview

```
game-app/game-headed ──→ game-core, ai, domain-data, map-data, lobby-client, lib/feign-common, lib/java-extras, lib/swing-lib, lib/websocket-client
game-app/game-headless ─→ game-core, ai, domain-data, lobby-client, lib/java-extras
game-app/ai ───────────→ game-core, lib/java-extras
game-app/game-core ────→ domain-data, map-data, game-relay-server, lobby-client, lib/java-extras, lib/websocket-client, lib/xml-reader
game-app/game-relay-server → http-clients/lobby-client-data, lib/feign-common, lib/websocket-client, lib/websocket-server
http-clients/lobby-client → domain-data, lib/feign-common, lib/java-extras, lib/websocket-client
```

## Build & Development

- **Java version**: JDK 25. The Gradle toolchain does not download it: a JDK 25 must be installed;
  point `JAVA_HOME` at it.
- **Build tool**: Gradle with Kotlin DSL, configuration cache enabled
- **Formatting**: Google Java Format via Spotless (`./gradlew spotlessApply`)
- **Static analysis**: PMD (`.build/pmd.xml`)

### Common Commands

```bash
# Build and run the desktop client
./gradlew :game-headed:run

# Run all checks (formatting + tests + static analysis + custom checks)
./verify

# Run all tests
./gradlew test

# Run tests for a specific module
./gradlew :game-core:test

# Run a specific test class
./gradlew :game-core:test --tests games.strategy.triplea.UnitUtilsTest

# Apply formatting
./gradlew spotlessApply
```

### Before Finishing a Change

- Run `./gradlew spotlessApply` and the tests of every changed module (`./gradlew :<module>:test`);
  `./verify` runs everything CI runs.
- Add or update tests for changed behaviour.
- If the change makes a statement in an `AGENTS.md` file or under `docs/` wrong, fix it in the
  same change.
- Keep a change to one purpose; see `.github/CONTRIBUTING.md` and `docs/project/pull-requests.md`
  for the PR guidelines.

## Code Conventions

- Follows [Google Java Style](https://google.github.io/styleguide/javaguide.html)
- Uses **Lombok** for boilerplate reduction (`@Getter`, `@Builder`, etc.)
- Prefer `Optional` return types over returning `null`; annotate unavoidable nulls with `@Nullable`
- Avoid boolean method parameters — use overloads, enums, or factory methods
- Favor constructor injection, avoid setters
- Favor immutability — avoid mutating variables and parameters
- Use step-down method ordering (callers above callees)
- Define variables close to their usage
- Use `var` when the variable name makes the type obvious
- Use `List.of()`, `Map.of()`, `Set.of()` over `Collections.*` methods
- Refer to objects by interfaces (e.g., `Collection<>` not `ArrayList<>`)
- Report problems with `Report` (`org.triplea.report`), never with a logger: a logged warning or error
  opens a dialog for the player. See
  [Error handling and logging](docs/development/error-handling-and-logging.md)
- TODO comments must include a tracking token (e.g., `TODO: Issue#1234`)

## Design

Read [Code design](docs/development/code-conventions/code-design.md) before you write or restructure
Java code.

## Testing

- JUnit 5 with AssertJ `assertThat` assertions (the standard for all tests)
- Mockito for mocking
- AssertJ is the standard assertion library; some older tests still use JUnit or Hamcrest matchers, but new tests should use AssertJ
- WireMock for HTTP stubbing
- Test fixtures shared from `:game-core` via `testFixtures` — use `TestMapGameData` enum and
  `TestMapGameDataLoader` to load test map data

## Architecture Concepts

The engine is built around these core abstractions (see `docs/development/engine-code-overview.md`):

- **GameData**: Central game state object, parsed from XML map files. Contains territories, players, units, resources,
  production rules, and relationships.
- **Delegates**: Encapsulate logic for one step of a game turn (e.g., movement, combat, purchasing, placement).
  Delegates communicate through `DelegateBridge` and use `ChangeFactory` to create state changes.
- **GamePlayer**: Handles user interaction — can be a human GUI, AI, or network player.
- **Changes**: All game state mutations go through `Change` objects created by `ChangeFactory`, applied via
  `DelegateBridge.addChange()`. This enables network synchronization.
- **Attachments**: Extensible name-value pairs attached to game entities (units, territories, players) that allow maps
  to customize game rules.

### Important Compatibility Constraints

- **Save-game compatibility**: Do NOT rename or delete private fields of classes extending `GameDataComponent`, and do
  NOT change their packages. Game saves use Java serialization.
- **Network compatibility**: Methods annotated `@RemoteActionCode` (in remote delegate interfaces like
  `IBattleDelegate`, `IMoveDelegate`, etc.) are invoked over the network. Their API signatures must not change, unless
  `NetworkVersion.CURRENT` is increased, which keeps players on different versions from joining each other. Games over
  the websocket relay don't check it yet.
- **Map XML compatibility**: Maps are community content. Changes to XML parsing or attachments must keep existing map
  XMLs loading and behaving the same (see "Compatibility Breakers" in `.github/CONTRIBUTING.md`).

## Key Domain Terms

- **Node**: Player name + IP address/port of a human player
- **PlayerId**: A playable side/faction in a map
- **Map**: Collection of files (images, polygons, properties, game XMLs)
- **Game/Game XML**: A specific XML configuration within a map
- **Delegate**: Game logic for one step of a turn
- **Battle Round**: Both sides firing; a battle has multiple rounds
- **First Strike**: Units with `isFirstStrike` fire before the general phase
- **AA**: Anti-aircraft units that fire in a targeted phase before general combat
