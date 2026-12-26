package games.strategy.engine.framework;

import static games.strategy.triplea.xml.TestMapInstaller.installMap;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.history.History;
import games.strategy.engine.history.HistoryNode;
import games.strategy.engine.history.HistoryWriter;
import games.strategy.triplea.delegate.AbstractMoveDelegate;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.triplea.io.IoUtils;

/**
 * Replays a game that was taken back to an earlier point: Germany gets three infantry, then moves
 * its first unit to Karelia. The move is undone, which leaves that unit at the end of Germany's
 * list.
 */
class GameReplayTest extends AbstractClientSettingTestCase {
  @TempDir private Path mapsFolder;
  private Path gameXml;
  private GameData game;
  private Territory germany;
  private List<UUID> unitsBeforeTheMove;

  @BeforeEach
  void playAndGoBack() throws IOException {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    gameXml = installMap(mapsFolder, "Revised", "revised_test.xml");
    game = GameParser.parse(gameXml, false).orElseThrow();
    germany = game.getMap().getTerritoryOrThrow("Germany");
    final Territory karelia = game.getMap().getTerritoryOrThrow("Karelia S.S.R.");
    final GamePlayer germans = game.getPlayerList().getPlayerId("Germans");
    final UnitType infantry = game.getUnitTypeList().getUnitTypeOrThrow("infantry");
    final HistoryWriter writer = game.getHistory().getHistoryWriter();
    writer.startNextRound(1);
    writer.startNextStep("germanPlace", "place", germans, "Place Units");
    writer.startEvent("units placed");
    perform(ChangeFactory.addUnits(germany, infantry.create(3, germans)));
    unitsBeforeTheMove = idsOfUnitsInGermany(game);
    final History history = game.getHistory();
    final HistoryNode beforeTheMove = history.getLastNode();
    writer.startEvent("the move");
    perform(
        ChangeFactory.moveUnits(germany, karelia, List.of(germany.getUnits().iterator().next())));
    history.enableSeeking(null);
    history.removeAllHistoryAfterNode(beforeTheMove);
  }

  private void perform(final Change change) {
    game.performChange(change);
    game.getHistory().getHistoryWriter().addChange(change);
  }

  @Test
  void unitsAreBackInTheirOldOrder() {
    assertThat(idsOfUnitsInGermany(game))
        .as("undoing the move alone")
        .isNotEqualTo(unitsBeforeTheMove);

    final GameData replayed = GameReplay.replay(game).orElseThrow();

    assertThat(idsOfUnitsInGermany(replayed)).isEqualTo(unitsBeforeTheMove);
  }

  @Test
  void saveOfReplayedGamePointsToTheMap() throws Exception {
    assertThat(saveAsText(game)).as("without a replay").doesNotStartWith("TRIPLEA-JSONL");

    final GameData replayed = GameReplay.replay(game).orElseThrow();

    assertThat(saveAsText(replayed)).startsWith("TRIPLEA-JSONL");
  }

  @Test
  void delegatesKeepTheirState() {
    AbstractMoveDelegate.getBattleTracker(game).getConquered().add(germany);

    final GameData replayed = GameReplay.replay(game).orElseThrow();

    assertThat(AbstractMoveDelegate.getBattleTracker(replayed).getConquered())
        .containsExactly(replayed.getMap().getTerritoryOrThrow("Germany"));
  }

  @Test
  void gameThatWasAlteredOutsideOfItsHistoryIsNotReplayed() {
    germany.setOwner(game.getPlayerList().getPlayerId("Russians"));

    assertThat(GameReplay.replay(game)).isEmpty();
  }

  @Test
  void gameWithResourcesFromOutsideOfItsHistoryIsNotReplayed() {
    final GamePlayer germans = game.getPlayerList().getPlayerId("Germans");
    germans.getResources().addResource(game.getResourceList().getResourceOrThrow("PUs"), 1);

    assertThat(GameReplay.replay(game)).isEmpty();
  }

  @Test
  void gameWithUnitMovedOutsideOfItsHistoryIsNotReplayed() {
    final Unit unit = germany.getUnits().iterator().next();
    germany.getUnitCollection().remove(unit);
    game.getMap().getTerritoryOrThrow("Karelia S.S.R.").getUnitCollection().add(unit);

    assertThat(GameReplay.replay(game)).isEmpty();
  }

  @Test
  void gameWhoseMapWasUpdatedIsNotReplayed() throws Exception {
    Files.writeString(gameXml, "<!-- new version -->", StandardOpenOption.APPEND);

    assertThat(GameReplay.replay(game)).isEmpty();
  }

  @Test
  void gameOfUnknownMapVersionIsNotReplayed() {
    assertThat(GameReplay.replay(TestMapGameData.REVISED.getGameData())).isEmpty();
  }

  private static List<UUID> idsOfUnitsInGermany(final GameData data) {
    return data.getMap().getTerritoryOrThrow("Germany").getUnits().stream()
        .map(Unit::getId)
        .toList();
  }

  private static String saveAsText(final GameData data) throws IOException {
    final byte[] save = IoUtils.writeToMemory(os -> GameDataManager.saveGameText(os, data));
    return IoUtils.readFromMemory(
        save, in -> new String(new GZIPInputStream(in).readAllBytes(), StandardCharsets.UTF_8));
  }
}
