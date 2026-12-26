package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonObject;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.data.gameparser.GameParsingValidation;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.ServerGame;
import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.engine.history.HistoryRecords;
import games.strategy.engine.random.IRandomSource;
import games.strategy.triplea.ai.AiRandom;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapInstaller;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.triplea.io.IoUtils;

/**
 * Plays all-AI games, and saves them as text at many points, eg: while the dice of a battle are
 * rolled. Such a save holds no map and nothing Java-serialized, but it must load the same game as a
 * Java save does, and that must go on in the same way.
 */
class MapPointerGamesTest {
  @TempDir private static Path mapsFolder;

  private static final String[] FIELDS_WITHOUT_EFFECT = {
    // a condition sets it before each use
    "AbstractRulesAttachment.territoryCount",
    // only sorts the options for display
    "GameProperties.ordering",
    // caches
    "GamePlayer.techAttachment",
    "ProductionFrontier.cachedRules",
    "RepairFrontier.cachedRules",
    "UnitType.unitAttachment",
    "UnitAttachment.canNotTarget",
    "UnitAttachment.canNotBeTargetedBy",
    // for exporting a game that was not saved yet
    "GameData.attachmentOrderAndValues",
  };

  @BeforeAll
  static void setUp() throws IOException {
    GameTestUtils.setUp();
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
  }

  @AfterEach
  void restoreRandomness() {
    Unit.setIdSource(null);
    AiRandom.setSource(null);
  }

  @ParameterizedTest
  @CsvSource({
    "Test1.xml, 20, 5",
    "ww2v2.xml, 80, 40",
    // has conditions that count, and politics
    "WW2v3-1941.xml, 80, 40",
    "ww2global40.xml, 80, 60",
    "Pacific_Theater_Solo_Challenge.xml, 40, 20",
    // has players that can be disabled
    "imperialism_1974_board_game.xml, 60, 10",
  })
  void loadedGameIsTheSameAsFromJavaSave(
      final String mapXml, final int stepCount, final int rollsBetweenSaves) throws Exception {
    useSeed(0);
    final GameData data = startOn(mapXml);
    disableOnePlayer(data);
    assertTextSaveIsLikeJavaSave(data, "before the start");
    final ServerGame game = GameTestUtils.setUpGameWithAis(data, PlayerTypes.FAST_AI);
    game.setStopGameOnDelegateExecutionStop(true);
    final int[] rolls = {0};
    game.setRandomSource(
        new SeededDice(
            0,
            () -> {
              if (++rolls[0] % rollsBetweenSaves == 0) {
                assertTextSaveIsLikeJavaSave(data, "at dice roll " + rolls[0]);
              }
            }));

    game.setUpGameForRunningSteps();
    for (int step = 1; step <= stepCount && !game.isGameOver(); step++) {
      game.runNextStep();
      if (step % 10 == 0) {
        assertTextSaveIsLikeJavaSave(data, "after step " + step);
      }
    }

    assertThat(rolls[0])
        .as("enough dice for a save during a battle")
        .isGreaterThanOrEqualTo(rollsBetweenSaves);
    if (!game.isGameOver()) {
      game.stopGame();
    }
  }

  @ParameterizedTest
  @CsvSource({
    "Test1.xml, 10",
    "ww2v2.xml, 45",
    "WW2v3-1941.xml, 60",
    "imperialism_1974_board_game.xml, 40",
  })
  void gameGoesOnLikeFromJavaSave(final String mapXml, final int stepCount) throws Exception {
    useSeed(1);
    final GameData data = startOn(mapXml);
    final ServerGame game = GameTestUtils.setUpGameWithAis(data, PlayerTypes.FAST_AI);
    game.setRandomSource(new SeededDice(2, () -> {}));
    game.setUpGameForRunningSteps();
    for (int step = 0; step < stepCount; step++) {
      game.runNextStep();
    }
    final byte[] textSave = saveAsText(data);
    final byte[] javaSave = saveAsJava(data);
    game.stopGame();

    final GameData afterTextSave = playOneRound(load(textSave));
    final GameData afterJavaSave = playOneRound(load(javaSave));

    assertThat(writeHistory(afterTextSave))
        .hasSizeGreaterThan(writeHistory(load(textSave)).size())
        .isEqualTo(writeHistory(afterJavaSave));
    assertThat(
            findDifferences(
                afterJavaSave,
                afterTextSave,
                // the ids of battles are random
                "GameData.battleRecordsList",
                "GameData.gameHistory"))
        .isEmpty();
  }

  /** The saves of older releases don't say which version of its map a game was started on. */
  @Test
  void gamesOfOlderReleasesAreSavedAsJava() throws Exception {
    for (final Path save : TestDataFileLister.listFilesInTestClasspathDir("save-games")) {
      final GameData data = GameDataManager.loadGame(save).orElseThrow();

      final byte[] newSave = saveAsText(data);

      final String name = save.getFileName().toString();
      assertThat(unzip(newSave)).as(name).doesNotStartWith("TRIPLEA-JSONL");
      assertThat(findDifferences(data, load(newSave))).as(name).isEmpty();
    }
  }

  /** Starts a game like the client does. */
  private static GameData startOn(final String mapXml) throws IOException {
    final Path source = Path.of("src", "test", "resources", "map-xmls", mapXml);
    final Path installed = TestMapInstaller.installMap(mapsFolder, mapXml, source);
    final GameData data = GameParser.parse(installed, false).orElseThrow();
    assertThat(new GameParsingValidation(data).validate()).isEmpty();
    return data;
  }

  private static void disableOnePlayer(final GameData data) {
    data.getPlayerList().getPlayers().stream()
        .filter(GamePlayer::getCanBeDisabled)
        .findFirst()
        .ifPresent(disabled -> data.preGameDisablePlayers(disabled::equals));
  }

  private static void assertTextSaveIsLikeJavaSave(final GameData data, final String when) {
    try {
      final byte[] save = saveAsText(data);

      assertThat(unzip(save)).as(when).startsWith("TRIPLEA-JSONL");
      final GameData loaded = load(save);
      assertThat(findDifferences(load(saveAsJava(data)), loaded)).as(when).isEmpty();
      assertThat(findDifferences(data, loaded)).as(when + ", from the running game").isEmpty();
    } catch (final IOException e) {
      throw new AssertionError(when, e);
    }
  }

  private static List<String> findDifferences(
      final GameData expected, final GameData actual, final String... moreIgnoredFields) {
    final List<String> ignoredFields = new ArrayList<>(List.of(FIELDS_WITHOUT_EFFECT));
    ignoredFields.addAll(List.of(moreIgnoredFields));
    return ObjectGraphDiff.between(
        withDelegates(expected), withDelegates(actual), ignoredFields.toArray(String[]::new));
  }

  /** The delegates are a transient field of the game. */
  private static Map<String, Object> withDelegates(final GameData data) {
    final Map<String, Object> objects = new HashMap<>();
    objects.put("game", data);
    data.getDelegates().forEach(d -> objects.put("delegate " + d.getName(), d.saveState()));
    return objects;
  }

  /** Rolls and decides the same each time that it is called. */
  private static GameData playOneRound(final GameData data) {
    useSeed(3);
    final ServerGame game = GameTestUtils.setUpGameWithAis(data, PlayerTypes.FAST_AI);
    game.setStopGameOnDelegateExecutionStop(true);
    game.setRandomSource(new SeededDice(4, () -> {}));
    game.setUpGameForRunningSteps();
    for (int step = 0; step < data.getSequence().size() && !game.isGameOver(); step++) {
      game.runNextStep();
    }
    if (!game.isGameOver()) {
      game.stopGame();
    }
    return data;
  }

  private static void useSeed(final long seed) {
    final Random unitIds = new Random(seed);
    Unit.setIdSource(() -> new UUID(unitIds.nextLong(), unitIds.nextLong()));
    final Random aiRandom = new Random(seed);
    AiRandom.setSource(() -> aiRandom);
  }

  /**
   * Returns the history, with every change and every roll. Leaves out what is random in any two
   * games: the ids of battles, and the order in which the players join.
   */
  private static List<String> writeHistory(final GameData data) {
    final List<String> lines = new ArrayList<>();
    for (final JsonObject json : new HistoryRecords(new GameRefResolver(data)).writeAll()) {
      final String line = json.toString();
      if (!line.contains("BattleRecords\"") && !line.contains("now being played by")) {
        lines.add(line);
      }
    }
    return lines;
  }

  private static byte[] saveAsText(final GameData data) throws IOException {
    return IoUtils.writeToMemory(os -> GameDataManager.saveGameText(os, data));
  }

  private static byte[] saveAsJava(final GameData data) throws IOException {
    return IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, data));
  }

  private static GameData load(final byte[] save) throws IOException {
    return IoUtils.readFromMemory(save, GameDataManager::loadGame).orElseThrow();
  }

  private static String unzip(final byte[] save) throws IOException {
    try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(save))) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static final class SeededDice implements IRandomSource {
    private final Random random;
    private final Runnable beforeRoll;

    SeededDice(final long seed, final Runnable beforeRoll) {
      random = new Random(seed);
      this.beforeRoll = beforeRoll;
    }

    @Override
    public int getRandom(final int max, final String annotation) {
      beforeRoll.run();
      return random.nextInt(max);
    }

    @Override
    public int[] getRandom(final int max, final int count, final String annotation) {
      beforeRoll.run();
      return random.ints(count, 0, max).toArray();
    }
  }
}
