package games.strategy.engine.framework;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.MoreCollectors;
import games.strategy.engine.data.Change;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.TechnologyFrontier;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.triplea.delegate.AbstractMoveDelegate;
import games.strategy.triplea.delegate.AbstractUndoableMove;
import games.strategy.triplea.delegate.ExecutionStack;
import games.strategy.triplea.delegate.IExecutable;
import games.strategy.triplea.delegate.TechAdvance;
import games.strategy.triplea.delegate.UndoableMove;
import games.strategy.triplea.delegate.battle.IBattle;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.battle.MustFightBattle;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapInstaller;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.triplea.io.IoUtils;

/**
 * Converts real saves, which don't say on which version of the map they began. Uses real files,
 * because the installed map decides whether that works.
 */
class OldSaveConverterTest extends AbstractClientSettingTestCase {
  private static final String SAVE = "minimap_land_battle_before_aa_roll";

  @TempDir private Path mapsFolder;

  @BeforeEach
  void turnTextSavesOn() {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    ClientSetting.writeTextSaveFormat.setValue(true);
  }

  @ParameterizedTest
  @CsvSource({
    "minimap_air_battle_before_attackers_roll, air_battle_test.xml",
    "minimap_air_battle_before_defenders_roll, air_battle_test.xml",
    "minimap_air_battle_selecting_interceptors, air_battle_test.xml",
    "minimap_land_battle_before_aa_roll, minimap.xml",
    "minimap_land_battle_before_bombardment_roll, minimap.xml",
    "minimap_loading_before_aa_roll, minimap.xml",
    "minimap_move_before_aa_roll, minimap.xml",
    "minimap_sea_battle_selecting_casualties, minimap.xml",
    "revised_raid_before_aa_roll, revised_test.xml",
    "revised_raid_before_bombing_roll, revised_test.xml",
    "revised_raid_confirming_aa_casualties, revised_test.xml",
  })
  void convertedGameIsTheSame(final String save, final String mapXml) throws Exception {
    installMapOf(save, mapXml);

    final GameData game = open(save);

    assertThat(isConverted(game)).isTrue();
    assertThat(describeUnits(game)).isEqualTo(describeUnits(openAsJava(save)));
    assertThat(IoUtils.writeToMemory(out -> GameDataManager.saveGameText(out, game)))
        .as("the next save")
        .satisfies(OldSaveConverterTest::assertIsText);
  }

  private static List<String> describeUnits(final GameData data) {
    return data.getMap().getTerritories().stream()
        .flatMap(
            territory ->
                territory.getUnits().stream()
                    .map(
                        unit ->
                            "%s: %s %s, %d hits, moved %s"
                                .formatted(
                                    territory.getName(),
                                    unit,
                                    unit.getId(),
                                    unit.getHits(),
                                    unit.getAlreadyMoved())))
        .toList();
  }

  private static void assertIsText(final byte[] save) throws IOException {
    assertThat(new GZIPInputStream(new ByteArrayInputStream(save)).readNBytes(13))
        .asString()
        .isEqualTo("TRIPLEA-JSONL");
  }

  @Test
  void saveIsNotConvertedIfTextSavesAreOff() throws Exception {
    installMapOf(SAVE, "minimap.xml");
    ClientSetting.writeTextSaveFormat.setValue(false);

    assertOpensAsBefore(SAVE);
  }

  /** The host has the same Java objects, and both sides must stay the same. */
  @Test
  void gameFromTheNetworkIsNotConverted() throws Exception {
    installMapOf(SAVE, "minimap.xml");

    try (InputStream save = Files.newInputStream(pathOf(SAVE))) {
      assertThat(isConverted(GameDataManager.loadGame(save).orElseThrow())).isFalse();
    }
  }

  @Test
  void saveWithoutItsMapOpensAsBefore() throws Exception {
    assertOpensAsBefore(SAVE);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "renamed territory | \"blue capitol\" | \"yellow capitol\" | unknown TERRITORY: blue capitol",
        "missing connection | <connection t1=\"sea zone 1\" t2=\"sea zone 2\"/> | | .connections",
        "other cost | resource=\"PUs\" quantity=\"3\" | resource=\"PUs\" quantity=\"4\" | .cost",
      })
  void saveWhoseMapChangedTooMuchOpensAsBefore(
      final String change, final String oldText, final String newText, final String reason)
      throws Exception {
    final Path gameXml = installMapOf(SAVE, "minimap.xml");
    replaceInMap(gameXml, oldText, newText == null ? "" : newText);

    assertThatThrownBy(() -> convert(SAVE, gameXml)).hasMessageContaining(reason);
    assertOpensAsBefore(SAVE);
  }

  @Test
  void saveWhoseMapIsBrokenOpensAsBefore() throws Exception {
    final Path gameXml = installMapOf(SAVE, "minimap.xml");
    replaceInMap(gameXml, "</game>", "");

    assertOpensAsBefore(SAVE);
  }

  /** The player gets no message, as nothing is wrong with the save. */
  private void assertOpensAsBefore(final String save) throws Exception {
    try (LogRecorder log = new LogRecorder(GameDataManager.class);
        LogRecorder parserLog = new LogRecorder(GameParser.class)) {
      final GameData game = open(save);

      assertThat(isConverted(game)).isFalse();
      assertThat(SavedGameDiff.between(openAsJava(save), game)).isEmpty();
      assertThat(log.getMessages()).isEmpty();
      assertThat(parserLog.getMessages()).isEmpty();
    }
  }

  @Test
  void unitsKeepTheValuesThatTheMapHadThen() throws Exception {
    final Path gameXml = installMapOf(SAVE, "minimap.xml");
    replaceInMap(
        gameXml,
        "<option name=\"movement\" value=\"1\"/>",
        "<option name=\"movement\" value=\"5\"/>");

    final GameData game = open(SAVE);

    assertThat(isConverted(game)).isTrue();
    assertThat(getMovementOfUnits(game)).isEqualTo(getMovementOfUnits(openAsJava(SAVE)));
  }

  private static List<Integer> getMovementOfUnits(final GameData data) {
    return data.getMap().getTerritories().stream()
        .flatMap(territory -> territory.getUnits().stream())
        .map(Unit::getMaxMovementAllowed)
        .toList();
  }

  /** The release that converts is an old one by then. Within this release, such a map is no use. */
  @Test
  void saveWhoseMapHasAnUnknownOptionCanBeConverted() throws Exception {
    final Path gameXml = installMapOf(SAVE, "minimap.xml");
    replaceInMap(
        gameXml,
        "<option name=\"movement\" value=\"1\"/>",
        "<option name=\"movement\" value=\"1\"/><option name=\"ofTheFuture\" value=\"1\"/>");

    assertThat(convert(SAVE, gameXml)).asString().startsWith("TRIPLEA-JSONL");
    assertThat(isConverted(open(SAVE))).isFalse();
  }

  /**
   * Text can't hold the steps of a release from before 2021. The class of the first one is still
   * there, so that the saves of that release open.
   */
  @Test
  void playerIsToldThatRoundOfBattleStartsAgain() throws Exception {
    installMapOf(SAVE, "minimap.xml");
    final GameData game = openAsJava(SAVE);
    final IBattle battle =
        game.getBattleDelegate().getBattleTracker().getPendingBattles(BattleType.NORMAL).stream()
            .collect(MoreCollectors.onlyElement());
    final Constructor<?> oldStep =
        Class.forName(MustFightBattle.class.getName() + "$1")
            .getDeclaredConstructor(MustFightBattle.class);
    oldStep.setAccessible(true);
    ((ExecutionStack) getField("stack", MustFightBattle.class).get(battle))
        .push((IExecutable) oldStep.newInstance(battle));
    final Path save = saveAsJava(game);

    try (LogRecorder log = new LogRecorder(GameDataManager.class)) {
      assertThat(isConverted(GameDataManager.loadGame(save).orElseThrow())).isTrue();
      assertThat(log.getMessages())
          .containsExactly(
              "The current round of the battle in "
                  + battle.getTerritory().getName()
                  + " starts again, with new dice. This save game is from an old version of "
                  + "TripleA, and can't be continued from the middle of such a round.");
    }
  }

  @Test
  void moveToUndoFromBeforeJune2022IsConverted() throws Exception {
    installMapOf(SAVE, "minimap.xml");
    final GameData game = openAsJava(SAVE);
    final Territory start = game.getMap().getTerritoryOrThrow("red capitol");
    final List<Unit> units = List.copyOf(start.getUnits());
    final Change change = ChangeFactory.removeUnits(start, units);
    // such a change doesn't say who owned the units
    getField("unitOwnerMap", change.getClass()).set(change, null);
    final UndoableMove move =
        new UndoableMove(units, new Route(start, game.getMap().getTerritoryOrThrow("red north 1")));
    move.addChange(change);
    getField("movesToUndo", AbstractMoveDelegate.class)
        .set(game.getMoveDelegate(), new ArrayList<>(List.of(move)));
    final Path save = saveAsJava(game);

    final GameData converted = GameDataManager.loadGame(save).orElseThrow();

    assertThat(isConverted(converted)).isTrue();
    assertThat(converted.getMoveDelegate().getMovesMade())
        .singleElement()
        .extracting(AbstractUndoableMove::getUnits)
        .isEqualTo(units);
  }

  @Test
  void technologyThatIsListedTwiceMakesNoDifference() throws Exception {
    installMapOf(SAVE, "minimap.xml");
    final GameData game = openAsJava(SAVE);
    final TechnologyFrontier frontier =
        game.getPlayerList().getPlayers().stream()
            .flatMap(player -> player.getTechnologyFrontierList().getFrontiers().stream())
            .filter(technologies -> !technologies.isEmpty())
            .findFirst()
            .orElseThrow();
    @SuppressWarnings("unchecked")
    final List<TechAdvance> technologies =
        (List<TechAdvance>) getField("techs", TechnologyFrontier.class).get(frontier);
    technologies.add(technologies.getFirst());

    assertThat(isConverted(GameDataManager.loadGame(saveAsJava(game)).orElseThrow())).isTrue();
  }

  private static Field getField(final String name, final Class<?> owner)
      throws ReflectiveOperationException {
    final Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }

  private Path saveAsJava(final GameData game) throws IOException {
    final Path save = mapsFolder.resolve("old.tsvg");
    GameDataManager.saveGame(Files.newOutputStream(save), game);
    return save;
  }

  @Test
  void damagedSaveGetsOneMessage() throws Exception {
    final Path damaged = mapsFolder.resolve("damaged.tsvg");
    final byte[] javaSave = unzip(SAVE);
    try (var out = new GZIPOutputStream(Files.newOutputStream(damaged))) {
      out.write(javaSave, 0, javaSave.length / 2);
    }

    try (LogRecorder log = new LogRecorder(GameDataManager.class)) {
      assertThat(GameDataManager.loadGame(damaged)).isEmpty();
      assertThat(log.getMessages()).hasSize(1);
    }
  }

  /** The converter gives the map version to a game that had none. */
  private static boolean isConverted(final GameData game) {
    return game.getGameXmlSha256() != null;
  }

  private static GameData open(final String save) {
    return GameDataManager.loadGame(pathOf(save)).orElseThrow();
  }

  private static GameData openAsJava(final String save) throws IOException {
    return GameDataManager.readJavaSave(new ByteArrayInputStream(unzip(save)));
  }

  private static byte[] convert(final String save, final Path gameXml) throws IOException {
    return OldSaveConverter.convert(unzip(save), gameXml, new ArrayList<>());
  }

  private static byte[] unzip(final String save) throws IOException {
    try (InputStream in = new GZIPInputStream(Files.newInputStream(pathOf(save)))) {
      return in.readAllBytes();
    }
  }

  private static Path pathOf(final String save) {
    return Path.of("src", "test", "resources", "save-games", "2026-12_" + save + ".tsvg");
  }

  /** Installs a map under the name that it has in the save. */
  private Path installMapOf(final String save, final String mapXml) throws IOException {
    final String[] names = OldSaveConverter.findMap(unzip(save));
    try (InputStream xml = getClass().getResourceAsStream("/" + mapXml)) {
      return TestMapInstaller.installMap(mapsFolder, names[0], names[1], xml.readAllBytes());
    }
  }

  private static void replaceInMap(final Path gameXml, final String oldText, final String newText)
      throws IOException {
    final String xml = Files.readString(gameXml);
    assertThat(xml).contains(oldText);
    Files.writeString(gameXml, xml.replace(oldText, newText));
  }
}
