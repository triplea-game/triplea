package games.strategy.engine.framework.startup.ui.panels.main.game.selector;

import static games.strategy.triplea.xml.TestMapInstaller.installMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.OtherMapVersion;
import games.strategy.engine.framework.SavedMapException;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.SavedMapQuestion.Answer;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.SavedMapQuestion.Download;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.triplea.io.FileUtils;

/** The problems come from real saves, so that they are the ones that a player gets. */
class SavedMapQuestionTest extends AbstractClientSettingTestCase {
  private static final String MAP_NAME = "Rock <b>& Roll</b>";

  @TempDir private Path mapsFolder;
  @TempDir private Path savesFolder;
  private Path gameXml;
  private Path save;

  @BeforeEach
  void saveGame() throws IOException {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    gameXml = installMap(mapsFolder, "map", "revised_test.xml");
    final Path mapYaml = mapsFolder.resolve("map").resolve("map.yml");
    Files.writeString(
        mapYaml, Files.readString(mapYaml).replace("map_name: map", "map_name: " + MAP_NAME));
    final GameData game = GameParser.parse(gameXml, false).orElseThrow();
    save = savesFolder.resolve("game.tsvg");
    GameDataManager.saveGameText(Files.newOutputStream(save), game);
  }

  private SavedMapException otherVersion() throws IOException {
    Files.writeString(gameXml, "<!-- new version -->", StandardOpenOption.APPEND);
    return problemWith(OtherMapVersion.REFUSED);
  }

  private SavedMapException doesNotFit() throws IOException {
    Files.writeString(
        gameXml,
        Files.readString(gameXml)
            .replace(
                "</unitInitialize>",
                "<unitPlacement unitType=\"infantry\" territory=\"Germany\" quantity=\"1\" "
                    + "owner=\"Germans\"/></unitInitialize>"));
    return problemWith(OtherMapVersion.ACCEPTED);
  }

  private SavedMapException notInstalled() throws IOException {
    FileUtils.deleteDirectory(mapsFolder.resolve("map"));
    return problemWith(OtherMapVersion.REFUSED);
  }

  /** The hash in the save stands for the value that the property had in the other release. */
  private SavedMapException otherEngine() throws IOException {
    final String text;
    try (InputStream in = new GZIPInputStream(Files.newInputStream(save))) {
      text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
    try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(save))) {
      out.write(
          text.replaceFirst("(\"UnitAttachment.bombingMaxDieSides\"):\"\\w+\"", "$1:\"0\"")
              .getBytes(StandardCharsets.UTF_8));
    }
    return problemWith(OtherMapVersion.REFUSED);
  }

  private SavedMapException problemWith(final OtherMapVersion otherMapVersion) {
    return catchThrowableOfType(
        SavedMapException.class, () -> GameDataManager.loadGame(save, otherMapVersion));
  }

  @Test
  void otherVersionCanBeUpdatedOrOpenedAnyway() throws Exception {
    final SavedMapQuestion question = SavedMapQuestion.about(otherVersion(), Download.UPDATE);

    assertThat(question.answers())
        .containsExactly(Answer.UPDATE, Answer.OPEN_ANYWAY, Answer.CANCEL);
    assertThat(question.defaultAnswer()).isEqualTo(Answer.UPDATE);
    assertThat(question.toHtml())
        .contains("also applies to your other save games")
        .contains("If you open it anyway");
  }

  @Test
  void openingAnywayIsNotTheDefaultIfThereIsNoUpdate() throws Exception {
    final SavedMapQuestion question = SavedMapQuestion.about(otherVersion(), Download.NONE);

    assertThat(question.answers()).containsExactly(Answer.OPEN_ANYWAY, Answer.CANCEL);
    assertThat(question.defaultAnswer()).isEqualTo(Answer.CANCEL);
    assertThat(question.toHtml()).contains("No newer version of the map was found");
  }

  @Test
  void otherVersionCanBeOpenedAnywayWithoutTheListOfMaps() throws Exception {
    final SavedMapQuestion question = SavedMapQuestion.about(otherVersion(), Download.UNKNOWN);

    assertThat(question.answers()).containsExactly(Answer.OPEN_ANYWAY, Answer.CANCEL);
    assertThat(question.toHtml())
        .contains("could not be loaded")
        .doesNotContain("No newer version of the map was found");
  }

  @Test
  void openingAnywayIsNotOfferedAgainOnceItFailed() throws Exception {
    final SavedMapQuestion question = SavedMapQuestion.about(doesNotFit(), Download.UPDATE);

    assertThat(question.answers()).containsExactly(Answer.UPDATE, Answer.CANCEL);
    assertThat(question.toHtml()).contains("Your save file is unchanged");
  }

  @ParameterizedTest
  @EnumSource(Download.class)
  void saveOfAnotherEngineCanOnlyBeOpenedAnyway(final Download download) throws Exception {
    final SavedMapQuestion question = SavedMapQuestion.about(otherEngine(), download);

    assertThat(question.answers()).containsExactly(Answer.OPEN_ANYWAY, Answer.CANCEL);
    assertThat(question.defaultAnswer()).isEqualTo(Answer.CANCEL);
    assertThat(question.toHtml())
        .contains("made with another version of TripleA")
        .contains("units may be stronger or weaker")
        .as("another map does not help")
        .doesNotContain("map");
  }

  @Test
  void missingMapCanBeDownloaded() throws Exception {
    final SavedMapQuestion question = SavedMapQuestion.about(notInstalled(), Download.NEW_MAP);

    assertThat(question.answers()).containsExactly(Answer.DOWNLOAD, Answer.CANCEL);
    assertThat(question.toHtml()).doesNotContain("other save games");
  }

  @Test
  void missingMapThatCannotBeDownloadedHasToBeInstalledByHand() throws Exception {
    final SavedMapQuestion question = SavedMapQuestion.about(notInstalled(), Download.NONE);

    assertThat(question.answers()).containsExactly(Answer.CANCEL);
    assertThat(question.toHtml()).contains("Install it yourself");
  }

  @Test
  void nameOfTheMapIsNotReadAsHtml() throws Exception {
    assertThat(SavedMapQuestion.about(otherVersion(), Download.NONE).toHtml())
        .contains("Rock &lt;b&gt;&amp; Roll&lt;/b&gt;");
  }
}
