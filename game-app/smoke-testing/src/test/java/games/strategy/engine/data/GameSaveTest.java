package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.framework.GameDataFileUtils;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameRunner;
import games.strategy.engine.framework.ServerGame;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;
import javax.swing.tree.DefaultMutableTreeNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.triplea.java.collections.IntegerMap;

/**
 * Saves an all-AI game and loads it back, on several maps.
 *
 * <p>Note: A variety of maps are used to ensure different engine features are exercised since
 * object serialization may run into errors that depend on the state of the object graph. For
 * example, if there's a non-null reference to a non-serializable object.
 */
class GameSaveTest {
  @TempDir private Path saveFolder;

  @BeforeAll
  public static void setUp() throws IOException {
    GameTestUtils.setUp();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Test1.xml",
        "minimap.xml",
        "ww2v2.xml",
        "Pacific_Theater_Solo_Challenge.xml",
        "imperialism_1974_board_game.xml"
      })
  void loadedGameMatchesTheSavedGame(String mapXmlPath) throws IOException {
    ServerGame game = GameTestUtils.setUpGameWithAis(mapXmlPath);
    game.setStopGameOnDelegateExecutionStop(true);
    for (int step = 0; step < 2; step++) {
      game.runNextStep();
    }
    damageAndMoveOneUnit(game.getData());
    Path saveFile = saveFolder.resolve("save" + GameDataFileUtils.getExtension());

    game.saveGame(saveFile);
    GameData loaded = GameDataManager.loadGame(saveFile).orElseThrow();

    GameData saved = game.getData();
    assertThat(loaded.getSequence().getRound()).isEqualTo(saved.getSequence().getRound());
    assertThat(loaded.getSequence().getStep().getName())
        .isEqualTo(saved.getSequence().getStep().getName());
    assertThat(describeTerritories(loaded)).isEqualTo(describeTerritories(saved));
    assertThat(describePlayers(loaded)).isEqualTo(describePlayers(saved));
    assertThat(describeHistory(loaded)).isEqualTo(describeHistory(saved));
    // Need to call stopGame() to ensure ProAI resets its static ConcurrentBattleCalculator, else
    // the next test will use the wrong GameData for simulation.
    game.stopGame();
  }

  @Test
  void savePostedToOtherPlayersStaysBinary() throws IOException {
    ServerGame game = GameTestUtils.setUpGameWithAis("Test1.xml");
    Path saveFile = saveFolder.resolve("save" + GameDataFileUtils.getExtension());

    ClientSetting.writeTextSaveFormat.setValue(true);
    // a bot writes no text saves at all
    System.clearProperty(GameRunner.TRIPLEA_HEADLESS);
    try {
      game.saveGameForOtherPlayers(saveFile);
    } finally {
      System.setProperty(GameRunner.TRIPLEA_HEADLESS, "true");
      ClientSetting.writeTextSaveFormat.resetValue();
    }

    try (InputStream save = new GZIPInputStream(Files.newInputStream(saveFile))) {
      // the first bytes of any Java serialized stream
      assertThat(save.readNBytes(2)).isEqualTo(new byte[] {(byte) 0xAC, (byte) 0xED});
    }
    assertThat(GameDataManager.loadGame(saveFile)).isPresent();
  }

  /** The first steps leave every unit as it started, so change one the way a battle would. */
  private static void damageAndMoveOneUnit(GameData data) {
    Territory territory =
        data.getMap().getTerritories().stream()
            .filter(t -> !t.getUnits().isEmpty())
            .findFirst()
            .orElseThrow();
    Unit unit = territory.getUnits().iterator().next();
    Change change =
        new CompositeChange(
            ChangeFactory.unitsHit(new IntegerMap<>(Map.of(unit, 1)), List.of(territory)),
            ChangeFactory.bombingUnitDamage(new IntegerMap<>(Map.of(unit, 2)), List.of(territory)),
            ChangeFactory.unitPropertyChange(
                unit, BigDecimal.ONE, Unit.PropertyName.ALREADY_MOVED));
    data.getHistory().getHistoryWriter().startEvent("A unit is damaged and moved");
    data.performChange(change);
    data.getHistory().getHistoryWriter().addChange(change);
  }

  /** Owner and units, with each unit's id, type, owner, damage and movement, by territory. */
  static Map<String, String> describeTerritories(GameData data) {
    return data.getMap().getTerritories().stream()
        .collect(
            Collectors.toMap(
                Territory::getName,
                t ->
                    t.getOwner().getName()
                        + t.getUnits().stream().map(GameSaveTest::describeUnit).sorted().toList()));
  }

  private static String describeUnit(Unit u) {
    return String.join(
        " ",
        u.getId().toString(),
        u.getType().getName(),
        u.getOwner().getName(),
        "hits=" + u.getHits(),
        "damage=" + u.getUnitDamage(),
        "moved=" + u.getAlreadyMoved());
  }

  /** Resources, unplaced units and relationships by player. */
  static Map<String, String> describePlayers(GameData data) {
    return data.getPlayerList().getPlayers().stream()
        .collect(
            Collectors.toMap(
                GamePlayer::getName,
                p ->
                    p.getResources()
                        + p.getUnits().stream()
                            .map(GameSaveTest::describeUnit)
                            .sorted()
                            .toList()
                            .toString()
                        + data.getPlayerList().getPlayers().stream()
                            .filter(other -> !other.equals(p))
                            .map(
                                other ->
                                    other.getName()
                                        + "="
                                        + data.getRelationshipTracker()
                                            .getRelationshipType(p, other)
                                            .getName())
                            .toList()));
  }

  private static List<String> describeHistory(GameData data) {
    return Collections.list(
            ((DefaultMutableTreeNode) data.getHistory().getRoot()).preorderEnumeration())
        .stream()
        .map(Object::toString)
        .toList();
  }
}
