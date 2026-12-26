package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.engine.framework.AutoSaveFileUtils;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.engine.framework.ServerGame;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.engine.history.HistoryNode;
import games.strategy.engine.history.HistoryRecords;
import games.strategy.engine.history.Round;
import games.strategy.engine.history.Step;
import games.strategy.engine.player.Player;
import games.strategy.engine.random.IRandomSource;
import games.strategy.net.LocalNoOpMessenger;
import games.strategy.net.Messengers;
import games.strategy.triplea.ResourceLoader;
import games.strategy.triplea.ai.AiRandom;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.display.HeadlessDisplay;
import games.strategy.triplea.xml.TestMapInstaller;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.triplea.io.IoUtils;
import org.triplea.sound.HeadlessSoundChannel;

/**
 * Plays all-AI games with the text save format on, and saves them from their history. Such a save
 * must point to its map like any other text save, and hold the game as it was at the picked line. A
 * mocked game would not do: what undoing gets wrong only shows in games with many kinds of changes.
 */
class SaveFromHistoryTest extends AbstractClientSettingTestCase {
  private static final String[] FIELDS_WITHOUT_EFFECT = {
    // a new history is empty until the first step, a cut one has the picked step
    "GameData.gameHistory",
    // has units that were made and never placed
    "GameData.unitsList",
    // counts from the start of the program, unlike in a save from the history
    "GameStep.runCount",
    // a condition sets these before each use
    "AbstractRulesAttachment.territoryCount",
    "AbstractRulesAttachment.eachMultiple",
    // only sorts the options for display
    "GameProperties.ordering",
    // caches
    "GamePlayer.techAttachment",
    "ProductionFrontier.cachedRules",
    "RepairFrontier.cachedRules",
    "UnitType.unitAttachment",
    "UnitAttachment.canNotTarget",
    "UnitAttachment.canNotBeTargetedBy",
  };

  @TempDir private Path mapsFolder;
  @TempDir private Path savesFolder;

  @BeforeEach
  void useSettings() {
    ClientSetting.writeTextSaveFormat.setValue(true);
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    ClientSetting.saveGamesFolderPath.setValue(savesFolder);
    ClientSetting.aiMovePauseDuration.setValue(0);
    ClientSetting.aiCombatStepPauseDuration.setValue(0);
  }

  @AfterEach
  void restoreRandomness() {
    Unit.setIdSource(null);
    AiRandom.setSource(null);
  }

  /** Compares the save from the history at each step with one that was made when it began. */
  @ParameterizedTest
  @CsvSource({"revised_test.xml, 45", "ww2v3_1941_test.xml, 45"})
  void eachStepIsSavedAsItWas(final String xml, final int stepCount) throws Exception {
    useSeed(0);
    final GameData data = startOn(xml);
    final Map<String, byte[]> savesBeforeSteps = new HashMap<>();
    final ServerGame game = setUpGameWithAis(data, 1);
    for (int i = 0; i < stepCount; i++) {
      savesBeforeSteps.put(currentStep(data), saveAsJava(data));
      game.runNextStep();
    }
    game.stopGame();
    final GameData viewed = openHistory(data);

    final List<Step> steps = findSteps(viewed);
    for (final Step step : steps) {
      final byte[] save = saveFromHistory(viewed, step);

      final String name = nameOf(step);
      assertThat(unzip(save)).as(name).startsWith("TRIPLEA-JSONL");
      assertThat(
              ObjectGraphDiff.between(
                  load(savesBeforeSteps.get(name)), load(save), FIELDS_WITHOUT_EFFECT))
          .as(name)
          .isEmpty();
    }
    assertThat(steps).hasSizeGreaterThan(20);
  }

  /** The running game has no battle or move under way, as the dialog for such a save asks for. */
  @ParameterizedTest
  @CsvSource({
    "revised_test.xml, 1 germanPurchase, 2 japanesePurchase",
    "ww2v3_1941_test.xml, 1 russianPurchase, 2 japanesePurchase"
  })
  void gameGoesOnLikeItDidFromThere(final String xml, final String picked, final String current)
      throws Exception {
    useSeed(1);
    final GameData data = startOn(xml);
    final ServerGame game = setUpGameWithAis(data, 2);
    runUntil(game, picked);
    final byte[] saveFromThen = saveAsJava(data);
    runUntil(game, current);
    game.stopGame();
    final GameData viewed = openHistory(data);
    final Step step =
        findSteps(viewed).stream().filter(s -> nameOf(s).equals(picked)).findAny().orElseThrow();

    final byte[] saveFromHistory = saveFromHistory(viewed, step);

    final List<String> expected = playOneRound(load(saveFromThen));
    assertThat(expected).hasSizeGreaterThan(200);
    assertThat(playOneRound(load(saveFromHistory))).isEqualTo(expected);
  }

  private GameData startOn(final String xml) throws IOException {
    return GameParser.parse(TestMapInstaller.installMap(mapsFolder, xml, xml), false).orElseThrow();
  }

  private static ServerGame setUpGameWithAis(final GameData data, final long diceSeed) {
    final Map<String, PlayerTypes.Type> playerTypes = new HashMap<>();
    data.getPlayerList()
        .getPlayers()
        .forEach(player -> playerTypes.put(player.getName(), PlayerTypes.FAST_AI));
    final Set<Player> players = data.getGameLoader().newPlayers(playerTypes);
    final LaunchAction launchAction = mock(LaunchAction.class);
    when(launchAction.getAutoSaveFileUtils()).thenReturn(new AutoSaveFileUtils());
    final ServerGame game =
        new ServerGame(
            data, players, Map.of(), new Messengers(new LocalNoOpMessenger()), launchAction);
    game.setDelegateAutosavesEnabled(false);
    game.setStopGameOnDelegateExecutionStop(true);
    game.setResourceLoader(new ResourceLoader(List.of()));
    game.setDisplay(new HeadlessDisplay());
    game.setSoundChannel(new HeadlessSoundChannel());
    game.setRandomSource(new SeededDice(new Random(diceSeed)));
    data.getGameLoader().startGame(game, players, launchAction, null);
    game.setUpGameForRunningSteps();
    return game;
  }

  private static void runUntil(final ServerGame game, final String step) {
    while (!currentStep(game.getData()).equals(step)) {
      game.runNextStep();
    }
  }

  private static String currentStep(final GameData data) {
    return data.getSequence().getRound() + " " + data.getSequence().getStep().getName();
  }

  private static String nameOf(final Step step) {
    return ((Round) step.getParent()).getRoundNo() + " " + step.getStepName();
  }

  /** Returns the steps with events, except the setup, which a save from before it runs again. */
  private static List<Step> findSteps(final GameData data) {
    return Collections.list(((HistoryNode) data.getHistory().getRoot()).preorderEnumeration())
        .stream()
        .filter(Step.class::isInstance)
        .map(Step.class::cast)
        .skip(1)
        .toList();
  }

  private static GameData openHistory(final GameData data) {
    final GameData viewed =
        GameDataUtils.cloneGameData(data, GameDataManager.Options.forSaveGame()).orElseThrow();
    viewed.getHistory().enableSeeking(null);
    return viewed;
  }

  private static byte[] saveFromHistory(final GameData viewed, final HistoryNode picked)
      throws IOException {
    final GameData game = TripleAFrame.getGameDataForSave(viewed, picked).orElseThrow();
    return IoUtils.writeToMemory(os -> GameDataManager.saveGameForFile(os, game));
  }

  /** Returns what happened since {@code data} was saved. */
  private static List<String> playOneRound(final GameData data) {
    useSeed(3);
    final int recordsBefore = writeEvents(data).size();
    final String step = currentStep(data);
    final ServerGame game = setUpGameWithAis(data, 4);
    final String sameStepOfNextRound =
        (data.getSequence().getRound() + 1) + step.substring(step.indexOf(' '));
    runUntil(game, sameStepOfNextRound);
    game.stopGame();
    final List<String> events = writeEvents(data);
    return events.subList(recordsBefore, events.size());
  }

  /** Writes the history without what is random in any two games: the ids of battles. */
  private static List<String> writeEvents(final GameData data) {
    final List<String> lines = new ArrayList<>();
    for (final JsonObject json : new HistoryRecords(new GameRefResolver(data)).writeAll()) {
      final String line = json.toString();
      if (!line.contains("BattleRecords\"") && !line.contains("now being played by")) {
        lines.add(line);
      }
    }
    return lines;
  }

  private static void useSeed(final long seed) {
    final Random unitIds = new Random(seed);
    Unit.setIdSource(() -> new UUID(unitIds.nextLong(), unitIds.nextLong()));
    final Random aiRandom = new Random(seed);
    AiRandom.setSource(() -> aiRandom);
  }

  private static byte[] saveAsJava(final GameData data) throws IOException {
    return IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, data));
  }

  private static GameData load(final byte[] save) throws IOException {
    return IoUtils.readFromMemory(save, GameDataManager::loadGame).orElseThrow();
  }

  private static String unzip(final byte[] save) throws IOException {
    return IoUtils.readFromMemory(
        save, in -> new String(new GZIPInputStream(in).readAllBytes(), StandardCharsets.UTF_8));
  }

  private record SeededDice(Random random) implements IRandomSource {
    @Override
    public int getRandom(final int max, final String annotation) {
      return random.nextInt(max);
    }

    @Override
    public int[] getRandom(final int max, final int count, final String annotation) {
      return random.ints(count, 0, max).toArray();
    }
  }
}
