package games.strategy.engine.framework;

import static games.strategy.triplea.xml.TestMapInstaller.installMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.gson.JsonObject;
import games.strategy.engine.data.Change;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.framework.SavedMapException.Problem;
import games.strategy.engine.history.HistoryWriter;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.triplea.io.FileUtils;
import org.triplea.io.IoUtils;
import org.triplea.java.function.ThrowingConsumer;

/**
 * A text save points to its map instead of holding it. If that would not give the same game, the
 * save is a Java save. Uses real files, because the installed maps decide about that.
 */
class MapPointerSaveTest extends AbstractClientSettingTestCase {
  @TempDir private Path mapsFolder;
  private Path gameXml;
  private GameData game;

  @BeforeEach
  void startGame() throws IOException {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    gameXml = installMap(mapsFolder, "Revised", "revised_test.xml");
    game = GameParser.parse(gameXml, false).orElseThrow();
  }

  @Test
  void saveHoldsNeitherTheMapNorTheGame() throws Exception {
    playSomeMoves(game);

    final String save = unzip(saveAsText(game));

    assertThat(save)
        .contains("\"mapName\":\"Revised\",\"gameName\":\"Game of Revised\"")
        // how the bytes of a Java object start in Base64
        .doesNotContain("rO0AB");
  }

  @Test
  void loadedGameIsTheSameAsFromJavaSave() throws Exception {
    playSomeMoves(game);

    final GameData loaded = load(saveAsText(game));

    assertThat(SavedGameDiff.between(load(saveAsJava(game)), loaded)).isEmpty();
  }

  /** None of these has a {@code Change}, so the history doesn't bring them back. */
  @Test
  void valuesThatChangeWithoutBeingInTheHistoryAreLoaded() throws Exception {
    game.getProperties().getEditablePropertiesByName().get("Low Luck").validateAndSet(true);
    game.getProperties()
        .getPlayerProperty("Germans Income Percentage")
        .orElseThrow()
        .validateAndSet(150);
    game.getProperties().set("some.new.property", "value");
    game.getProperties().set("neutralCharge", null);
    game.getSequence().setRound(3);
    game.getSequence().setStepIndex(5);
    final GameStep firstStep = game.getSequence().getStep(0);
    firstStep.setMaxRunCount(0);
    firstStep.incrementRunCount();

    final byte[] save = saveAsText(game);
    final GameData loaded = load(save);

    assertThat(isText(save)).isTrue();
    assertThat(loaded.getProperties().get("Low Luck")).isEqualTo(true);
    assertThat(loaded.getProperties().get("Germans Income Percentage")).isEqualTo(150);
    assertThat(loaded.getProperties().get("some.new.property")).isEqualTo("value");
    assertThat(loaded.getProperties().get("neutralCharge")).isNull();
    assertThat(loaded.getSequence().getRound()).isEqualTo(3);
    assertThat(loaded.getSequence().getStepIndex()).isEqualTo(5);
    assertThat(loaded.getSequence().getStep(0).getMaxRunCount()).isEqualTo(0);
    assertThat(loaded.getSequence().getStep(0).getRunCount()).isEqualTo(1);
  }

  @Test
  void stepsOfDisabledPlayersStayRemoved() throws Exception {
    updateMap("<player name=\"Germans\"", "<player canBeDisabled=\"true\" name=\"Germans\"");
    game = GameParser.parse(gameXml, false).orElseThrow();
    game.preGameDisablePlayers(player -> player.getName().equals("Germans"));

    final byte[] save = saveAsText(game);
    final GameData loaded = load(save);

    assertThat(isText(save)).isTrue();
    assertThat(loaded.getPlayerList().getPlayerId("Germans").getIsDisabled()).isTrue();
    assertThat(loaded.getSequence().getSteps())
        .hasSameSizeAs(game.getSequence().getSteps())
        .noneMatch(
            step -> step.getPlayerId() != null && step.getPlayerId().getName().equals("Germans"));
  }

  @ParameterizedTest
  @EnumSource
  void gameLoadedFromAnySavePointsToItsMapAgain(final Format format) throws Exception {
    playSomeMoves(game);
    final GameData loaded = load(format == Format.TEXT ? saveAsText(game) : saveAsJava(game));

    final byte[] save = saveAsText(loaded);

    assertThat(isText(save)).isTrue();
    assertThat(SavedGameDiff.between(loaded, load(save))).isEmpty();
  }

  private enum Format {
    TEXT,
    JAVA
  }

  @Test
  void gameCanGoOnWhileItsCopyIsWritten() throws Exception {
    final ThrowingConsumer<OutputStream, IOException> writer =
        GameDataManager.copyForTextSave(game);
    playSomeMoves(game);

    final byte[] save = IoUtils.writeToMemory(writer::accept);

    assertThat(isText(save)).isTrue();
    final GameData atStart = GameParser.parse(gameXml, game.getStartingUnitIds()).orElseThrow();
    assertThat(load(save).getMap().getTerritoryOrNull("Karelia S.S.R.").getOwner().getName())
        .isEqualTo(atStart.getMap().getTerritoryOrNull("Karelia S.S.R.").getOwner().getName())
        .isNotEqualTo(game.getMap().getTerritoryOrNull("Karelia S.S.R.").getOwner().getName());
  }

  /** The text of the delegates and the Java save must be of the same moment. */
  @Test
  void gameCannotChangeWhileItIsCopied() throws Exception {
    final IDelegate delegate = mock(IDelegate.class);
    when(delegate.getName()).thenReturn("test");
    when(delegate.getDisplayName())
        .then(
            invocation -> {
              final CompletableFuture<Void> change =
                  CompletableFuture.runAsync(() -> game.acquireWriteLock().close());
              assertThat(change).failsWithin(Duration.ofMillis(100));
              return "Test";
            });
    game.addDelegate(delegate);

    GameDataManager.copyForTextSave(game);

    verify(delegate, atLeastOnce()).getDisplayName();
  }

  @Test
  void unitThatWasMadeButNeverPlacedMakesNoDifference() throws Exception {
    game.getUnitTypeList()
        .getUnitTypeOrThrow("infantry")
        .create(1, game.getPlayerList().getPlayerId("Germans"));

    assertThat(isText(saveAsText(game))).isTrue();
  }

  @Test
  void gameThatWasAlteredOutsideOfItsHistoryIsSavedAsJava() throws Exception {
    final Territory germany = game.getMap().getTerritoryOrNull("Germany");
    germany.setOwner(game.getPlayerList().getPlayerId("Russians"));

    final byte[] save = saveAsText(game);

    assertThat(isText(save)).isFalse();
    assertThat(load(save).getMap().getTerritoryOrNull("Germany").getOwner().getName())
        .isEqualTo("Russians");
  }

  @Test
  void gameWhoseHistoryIsNotTextIsSavedAsJava() throws Exception {
    playSomeMoves(game);
    game.getHistory().getHistoryWriter().setRenderingData("no event shows a text");

    final byte[] save = saveAsText(game);

    assertThat(isText(save)).isFalse();
    assertThat(SavedGameDiff.between(load(saveAsJava(game)), load(save))).isEmpty();
  }

  @Test
  void gameWhoseMapIsNotInstalledIsSavedAsJava() throws Exception {
    playSomeMoves(game);
    FileUtils.deleteDirectory(mapsFolder.resolve("Revised"));

    final byte[] save = saveAsText(game);

    assertThat(isText(save)).isFalse();
    assertThat(SavedGameDiff.between(load(saveAsJava(game)), load(save))).isEmpty();
  }

  @Test
  void gameWhoseMapWasUpdatedSinceItStartedIsSavedAsJava() throws Exception {
    updateMap("</game>", "<!-- new version --></game>");

    assertThat(isText(saveAsText(game))).isFalse();
  }

  @Test
  void missingMapIsReported() throws Exception {
    final Path save = Files.write(mapsFolder.resolve("save.tsvg"), saveAsText(game));
    FileUtils.deleteDirectory(mapsFolder.resolve("Revised"));

    assertThatThrownBy(() -> GameDataManager.loadGame(save, OtherMapVersion.ACCEPTED))
        .isInstanceOfSatisfying(
            SavedMapException.class,
            e -> {
              assertThat(e.getProblem()).isEqualTo(Problem.NOT_INSTALLED);
              assertThat(e.getMapName()).isEqualTo("Revised");
            })
        .hasMessage(
            "This save game needs the game 'Game of Revised' of the map 'Revised', "
                + "which is not installed here.");
    assertThat(GameDataManager.loadGame(save)).isEmpty();
  }

  @Test
  void gameThatTheInstalledMapLacksIsReportedAsMissing() throws Exception {
    final Path save = Files.write(mapsFolder.resolve("save.tsvg"), saveAsText(game));
    final Path mapYaml = mapsFolder.resolve("Revised").resolve("map.yml");
    Files.writeString(
        mapYaml, Files.readString(mapYaml).replace("Game of Revised", "Renamed game"));

    assertThatThrownBy(() -> GameDataManager.loadGame(save, OtherMapVersion.ACCEPTED))
        .isInstanceOfSatisfying(
            SavedMapException.class,
            e -> assertThat(e.getProblem()).isEqualTo(Problem.NOT_INSTALLED));
  }

  /**
   * An update goes to a folder with the name of the download, so the old version stays if its
   * folder has another name. Which of them is found first depends on the file system, so there is
   * an old one from before the right one, and another from after it.
   */
  @Test
  void saveOpensIfAnyFolderHasTheRightVersionOfTheMap() throws Exception {
    final Path save = Files.write(mapsFolder.resolve("save.tsvg"), saveAsText(game));
    updateMap("</game>", "<!-- other version --></game>");
    installRevisedIn("right");
    final Path otherVersion = installRevisedIn("copy");
    Files.copy(gameXml, otherVersion, StandardCopyOption.REPLACE_EXISTING);

    final GameData loaded = GameDataManager.loadGame(save, OtherMapVersion.REFUSED).orElseThrow();

    assertThat(loaded.getGameXmlSha256()).isEqualTo(game.getGameXmlSha256());
    assertThat(isText(saveAsText(loaded))).isTrue();
  }

  private Path installRevisedIn(final String folder) throws IOException {
    final Path xml = installMap(mapsFolder, folder, "revised_test.xml");
    Files.copy(
        mapsFolder.resolve("Revised").resolve("map.yml"),
        mapsFolder.resolve(folder).resolve("map.yml"),
        StandardCopyOption.REPLACE_EXISTING);
    return xml;
  }

  @Test
  void otherVersionOfTheMapIsReported() throws Exception {
    final Path save = Files.write(mapsFolder.resolve("save.tsvg"), saveAsText(game));
    updateMap("</game>", "<!-- new version --></game>");

    assertThatThrownBy(() -> GameDataManager.loadGame(save, OtherMapVersion.REFUSED))
        .isInstanceOfSatisfying(
            SavedMapException.class,
            e -> {
              assertThat(e.getProblem()).isEqualTo(Problem.OTHER_VERSION);
              assertThat(e.getMapName()).isEqualTo("Revised");
            })
        .hasMessage(
            "This save game was made with another version of the map 'Revised' "
                + "than the one installed here.");
    assertThat(GameDataManager.loadGame(save)).isEmpty();
  }

  @Test
  void playerCanTryAnotherVersionOfTheMap() throws Exception {
    playSomeMoves(game);
    final Path save = Files.write(mapsFolder.resolve("save.tsvg"), saveAsText(game));
    updateMap("</game>", "<!-- new version --></game>");

    final GameData loaded = GameDataManager.loadGame(save, OtherMapVersion.ACCEPTED).orElseThrow();

    assertThat(loaded.getMap().getTerritoryOrNull("Karelia S.S.R.").getOwner().getName())
        .isEqualTo("Germans");
    // from here on, the game belongs to the new version
    assertThat(isText(saveAsText(loaded))).isTrue();
  }

  @Test
  void otherVersionWithOtherUnitsAtTheStartDoesNotFit() throws Exception {
    final Path save = Files.write(mapsFolder.resolve("save.tsvg"), saveAsText(game));
    updateMap(
        "</unitInitialize>",
        "<unitPlacement unitType=\"infantry\" territory=\"Germany\" quantity=\"1\""
            + " owner=\"Germans\"/></unitInitialize>");

    assertThatThrownBy(() -> GameDataManager.loadGame(save, OtherMapVersion.ACCEPTED))
        .isInstanceOfSatisfying(
            SavedMapException.class,
            e -> assertThat(e.getProblem()).isEqualTo(Problem.DOES_NOT_FIT))
        .hasMessage(
            "This save game was made with another version of the map 'Revised', "
                + "and it does not work with the one installed here.");
  }

  /** The hash in the save stands for the value that the property had in the other release. */
  @Test
  void valueThatAnotherReleaseSetsIsReported() throws Exception {
    final String save =
        replaceHash("UnitAttachment.bombingMaxDieSides", "UnitAttachment.bombingMaxDieSides", "0");

    assertThatThrownBy(() -> load(save, OtherMapVersion.REFUSED))
        .isInstanceOfSatisfying(
            SavedMapException.class,
            e -> assertThat(e.getProblem()).isEqualTo(Problem.OTHER_ENGINE))
        .hasMessage(
            "This save game was made with another version of TripleA. "
                + "The one installed here gives some of its units or rules other values.");
    assertThat(load(save, OtherMapVersion.ACCEPTED).getMapName()).isEqualTo("Revised");
  }

  @Test
  void valueThatAnotherReleaseSetsIsNamedForTheLog() {
    final JsonObject hashes = GameHashRecord.write(game);
    hashes.getAsJsonObject("fields").addProperty("UnitAttachment.bombingMaxDieSides", "0");

    assertThat(GameHashRecord.findDifferences(hashes, game))
        .containsExactly("UnitAttachment.bombingMaxDieSides");
  }

  @Test
  void fieldThatOnlyOneReleaseHasMakesNoDifference() throws Exception {
    final String save =
        replaceHash(
            "UnitAttachment.bombingMaxDieSides", "UnitAttachment.fieldOfAnotherRelease", "0");

    assertThat(load(save, OtherMapVersion.REFUSED).getMapName()).isEqualTo("Revised");
  }

  private String replaceHash(final String field, final String newField, final String newHash)
      throws IOException {
    final String save = unzip(saveAsText(game));
    final String altered =
        save.replaceFirst("\"" + field + "\":\"\\w+\"", "\"" + newField + "\":\"" + newHash + "\"");
    assertThat(altered).isNotEqualTo(save);
    return altered;
  }

  private static GameData load(final String save, final OtherMapVersion otherMapVersion)
      throws IOException {
    return TextGameDataReader.load(
        new ByteArrayInputStream(save.getBytes(StandardCharsets.UTF_8)), otherMapVersion);
  }

  private void updateMap(final String oldText, final String newText) throws IOException {
    final String xml = Files.readString(gameXml);
    assertThat(xml).contains(oldText);
    Files.writeString(gameXml, xml.replace(oldText, newText));
  }

  /** Germany moves a unit, takes a territory with it, and gets a new one. */
  private static void playSomeMoves(final GameData data) {
    final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
    final Territory germany = data.getMap().getTerritoryOrNull("Germany");
    final Territory karelia = data.getMap().getTerritoryOrNull("Karelia S.S.R.");
    final UnitType infantry = data.getUnitTypeList().getUnitTypeOrThrow("infantry");
    final Unit unit =
        germany.getUnits().stream()
            .filter(u -> u.getType().equals(infantry))
            .findAny()
            .orElseThrow();
    final HistoryWriter history = data.getHistory().getHistoryWriter();
    history.startNextRound(1);
    history.startNextStep("germanCombatMove", "move", germans, "Combat Move");
    history.startEvent("a move");
    history.setRenderingData(List.of(unit));
    perform(
        data,
        new CompositeChange(
            ChangeFactory.moveUnits(germany, karelia, List.of(unit)),
            ChangeFactory.unitPropertyChange(
                unit, BigDecimal.ONE, Unit.PropertyName.ALREADY_MOVED)));
    perform(data, ChangeFactory.changeOwner(karelia, germans));
    perform(data, ChangeFactory.addUnits(germany, infantry.create(3, germans)));
  }

  private static void perform(final GameData data, final Change change) {
    data.performChange(change);
    data.getHistory().getHistoryWriter().addChange(change);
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

  private static boolean isText(final byte[] save) throws IOException {
    return unzip(save).startsWith("TRIPLEA-JSONL");
  }

  private static String unzip(final byte[] save) throws IOException {
    try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(save))) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
