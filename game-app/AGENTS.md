# game-app

The main application layer of TripleA, organized as several Gradle submodules.

## Module Map

| Module              | Purpose                                                                               |
|---------------------|---------------------------------------------------------------------------------------|
| `game-core`         | Core game engine: data model, delegates, networking; no Swing UI                      |
| `game-headed`       | Desktop GUI client — all Swing UI; the main user-facing application                   |
| `game-headless`     | Headless server ("bot") for hosting multiplayer games without a GUI                   |
| `ai`                | AI player implementations (FlowField algorithm, DoesNothing fallback)                 |
| `domain-data`       | Shared domain value objects used across client and server (UserName, ApiKey, etc.)    |
| `map-data`          | Map file parsing — XML game data and YAML map metadata                                |
| `game-relay-server` | WebSocket relay server that routes messages between the members of a game            |
| `smoke-testing`     | Save game compatibility tests — downloads save files and verifies they load correctly |

## Shared Conventions

All modules use the `triplea-java-library` convention plugin (from `gradle/build-logic`), which applies:

- Java 25 compilation
- Google Java Format via Spotless
- PMD static analysis
- JaCoCo code coverage, recorded only with `-Pcoverage`
