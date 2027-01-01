# game-app/smoke-testing

End-to-end smoke tests that verify game engine functionality by parsing map XMLs,
loading/saving games, and running all-AI games to completion.

## Module Structure

All source is under `src/test/java/games/strategy/engine/data/`. There is no main
source — this module is tests only.

| File | Purpose |
|------|---------|
| `ParseGameXmlsTest` | Parameterized test that parses every XML in `src/test/resources/map-xmls/` (~95 maps) via `GameParser.parse()` |
| `GameSaveCompatibilityTest` | Deserializes the old `.tsvg` save files in `src/test/resources/save-games/`, asserting all major `GameData` accessors return non-null |
| `SaveAfterHostLostTest` | Loses the host of a network game in the middle of a step, saves on the client, and plays on from that save |
| `NetworkGameTest` | Plays all-AI games between a host and a client over sockets and over a relay while an observer joins, and compares the three games. No message of a game may be refused, and none that the observer sends in the name of others may be taken |
| `GameSaveTest` | Starts all-AI games on selected maps, damages and moves a unit, saves them, and verifies that the loaded game matches |
| `MapPointerGamesTest` | Plays all-AI games on several maps and saves them as text at many points: the save holds neither the map nor anything Java-serialized, loads the same game field by field as a Java save, and goes on with the same result. A game of an older release is saved as Java |
| `ChangeSaversHistoryTest` | Plays the history of every save file of this release forwards and backwards, once with the changes as they are and once with the changes read from JSON, all written at the end of the game as in a save, and compares the two games field by field |
| `HistoryRecordsSaveTest` | Writes the history of every save file of this release as JSON records, adds them to the game at its start, and compares the two histories node by node and the two games at several nodes |
| `UndoAfterTextSaveTest` | Undoes the moves and placements of two saves in different orders, once as saved and once with the delegates read from text, and compares the two games field by field |
| `BattlesTextSaveTest` | Writes the battles of the save files as text, except for a few of old releases, reads them back and compares them field by field |
| `AttachmentValuesTest` | Writes the value of every attachment property that a map XML sets as JSON and reads it back, by itself and in a change of the property |
| `SaveWhileStepEndsTest` | Saves in the moment in which a step ends, and checks that the save is at the next step, so that the ended one doesn't run again |
| `AiGameTest` | Runs all-AI games (Pro AI) to completion on `Test1.xml` and `imperialism_1974_board_game.xml`, asserting victory conditions and unit counts |
| `ClientInSyncTest` | Plays all-AI games between a host and a client over a real connection, and compares both copies of the game at every step start, also for observers who join later |
| `NetworkedGame` | The host, client and observers of `ClientInSyncTest`, over the relay or sockets |
| `GameDataComparison` | Lists every difference between two copies of a game, by following all fields that a save would keep |
| `TechBuyingAi` | A `WeakAi` that rolls for technology every turn and can play on a client |
| `GameTestUtils` | Shared setup: configures headless mode, creates `ServerGame` with all Pro AI players, provides helpers for running game steps and counting units |
| `GameRewinder` | Takes the game of a save back to its start |
| `TestDataFileLister` | Lists files from a classpath directory for parameterized test providers |

## Build and Test Data

- `maxHeapSize = "2G"` is set because `AiGameTest` is memory-intensive (concurrent
  battle calculator threads deserialize `GameData` concurrently)

## Test Patterns

**Headless setup** — `GameTestUtils.setUp()` must be called in `@BeforeAll`:
- Sets `TRIPLEA_HEADLESS=true`, creates a temporary `.triplea-root` directory
- Uses `MemoryPreferences` to avoid touching real user settings
- Disables AI move/combat pauses for fast execution
- Calls `HeadlessLaunchAction.setSkipMapResourceLoading(true)`

**Creating a game** — `GameTestUtils.setUpGameWithAis(xmlName)`:
- Parses the XML, assigns `PlayerTypes.PRO_AI` to all players
- Creates a `ServerGame` with `LocalNoOpMessenger` (no network)
- Disables delegate autosaves
- Returns a game ready for `runNextStep()` or `saveGame()`

**Step-by-step execution** — `GameTestUtils.runStepsUntil(game, stepName)` runs game
steps until the named step is reached, used by AI tests that need to inspect state at
specific phases.
