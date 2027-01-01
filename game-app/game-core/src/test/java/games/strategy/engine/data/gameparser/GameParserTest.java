package games.strategy.engine.data.gameparser;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.NamedUnitHolder;
import games.strategy.engine.data.Unit;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.triplea.Constants;
import games.strategy.triplea.attachments.RulesAttachment;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.xml.TestMapGameDataLoader;
import games.strategy.triplea.xml.TestMapInstaller;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.triplea.util.Tuple;

final class GameParserTest {

  @Test
  @DisplayName("Verify backward compatibility can parse 1.8 maps")
  void backwardCompatibilityCheck() throws Exception {
    final GameData gameData = TestMapGameDataLoader.loadGameData("v1_8_map__270BC.xml");
    assertNotNullGameData(gameData);

    verifyLegacyPropertiesAreUpdated(gameData);
  }

  @Test
  void gameNameComesFromXmlWhenMapYamlHasNoEntryForIt(@TempDir final Path mapFolder)
      throws Exception {
    Files.writeString(
        mapFolder.resolve("map.yml"),
        """
        map_name: Some Map
        games:
        - game_name: Listed Game
          file_name: listed.xml
        """);
    final Path gameXml = mapFolder.resolve("listed - Copy.xml");
    try (InputStream minimap = getClass().getClassLoader().getResourceAsStream("minimap.xml")) {
      Files.copy(minimap, gameXml);
    }

    final GameData gameData = GameParser.parse(gameXml, false).orElseThrow();

    assertThat(gameData.getGameName()).isEqualTo("Minimap");
    assertThat(gameData.getMapName()).isEqualTo("Some Map");
  }

  @Test
  void brokenMapGivesAnErrorMessageUnlessItsLoadingWasCancelled(@TempDir final Path folder)
      throws Exception {
    final Path brokenMap = Files.writeString(folder.resolve("broken.xml"), "<game>");
    final ListAppender<ILoggingEvent> logEvents = new ListAppender<>();
    final Logger logger = (Logger) LoggerFactory.getLogger(GameParser.class);
    logger.addAppender(logEvents);
    logEvents.start();
    logger.setLevel(Level.WARN);
    try {
      Thread.currentThread().interrupt();
      assertThat(GameParser.parse(brokenMap, false)).isEmpty();
      assertThat(Thread.interrupted()).isTrue();
      assertThat(logEvents.list).isEmpty();

      assertThat(GameParser.parse(brokenMap, false)).isEmpty();
      assertThat(logEvents.list).hasSize(1);
    } finally {
      Thread.interrupted();
      logger.setLevel(null);
      logger.detachAppender(logEvents);
    }
  }

  @Test
  @DisplayName("A game knows which XML file it was started from, and which units that placed")
  void startOfTheGameIsRemembered(@TempDir final Path folder) throws Exception {
    final Path xml = TestMapInstaller.installMap(folder, "Test", "DelegateTest.xml");

    final GameData gameData = GameParser.parse(xml, false).orElseThrow();

    assertThat(gameData.getGameXmlSha256())
        .isEqualTo(GameParser.sha256(Files.readAllBytes(xml)))
        .matches("[0-9a-f]{64}");
    assertThat(gameData.getStartingUnitIds())
        .containsExactlyInAnyOrderElementsOf(
            gameData.getUnits().getUnits().stream().map(Unit::getId).toList());
    final GameData loaded =
        GameDataManager.loadGame(new ByteArrayInputStream(gameData.toBytes())).orElseThrow();
    assertThat(loaded.getGameXmlSha256()).isEqualTo(gameData.getGameXmlSha256());
    assertThat(loaded.getStartingUnitIds()).isEqualTo(gameData.getStartingUnitIds());
  }

  @Test
  @DisplayName("Parsing with the ids of the starting units gives the same units in every place")
  void startingUnitsGetTheGivenIds(@TempDir final Path folder) throws Exception {
    final Path xml = TestMapInstaller.installMap(folder, "Test", "DelegateTest.xml");
    final GameData original = GameParser.parse(xml, false).orElseThrow();

    final GameData copy = GameParser.parse(xml, original.getStartingUnitIds()).orElseThrow();

    assertThat(copy.getStartingUnitIds()).isEqualTo(original.getStartingUnitIds());
    assertThat(describeUnits(copy)).isEqualTo(describeUnits(original));
  }

  @Test
  @DisplayName("Option that only later releases know is skipped only if the caller wants that")
  void unknownOption(@TempDir final Path folder) throws Exception {
    final Path xml = TestMapInstaller.installMap(folder, "Revised", "revised_test.xml");
    final String known = "<option name=\"transportCost\" value=\"2\"/>";
    final String text = Files.readString(xml);
    assertThat(text).contains(known);
    Files.writeString(
        xml, text.replace(known, "<option name=\"optionOfTheFuture\" value=\"1\"/>" + known));

    assertThat(GameParser.parse(xml, false)).isEmpty();
    assertThat(GameParser.parse(xml, List.of())).isEmpty();
    assertThat(GameParser.parseForOldSave(xml).orElseThrow())
        .extracting(
            data -> data.getUnitTypeList().getUnitTypeOrThrow("infantry").getUnitAttachment())
        .extracting(UnitAttachment::getTransportCost)
        .as("the options after it are read")
        .isEqualTo(2);
  }

  private static List<String> describeUnits(final GameData gameData) {
    return Stream.<NamedUnitHolder>concat(
            gameData.getMap().getTerritories().stream(),
            gameData.getPlayerList().getPlayers().stream())
        .flatMap(
            holder ->
                holder.getUnitCollection().stream()
                    .map(unit -> holder.getName() + ": " + unit + " " + unit.getId()))
        .toList();
  }

  /** Asserts that we loaded a relatively complete looking game data. */
  private void assertNotNullGameData(final GameData gameData) {
    assertThat(gameData.getAttachmentOrderAndValues()).isNotNull();
    assertThat(gameData.getAllianceTracker().getAlliances()).isNotNull();
    assertThat(gameData.getBattleRecordsList()).isNotNull();
    assertThat(gameData.getDelegates()).isNotNull();
    assertThat(gameData.getDiceSides()).isNotNull();
    assertThat(gameData.getGameLoader()).isNotNull();
    assertThat(gameData.getGameName()).isNotNull();
    assertThat(gameData.getHistory().getLastNode()).isNotNull();
    assertThat(gameData.getMap().getTerritories()).isNotNull();
    assertThat(gameData.getPlayerList().getPlayers()).isNotNull();
    assertThat(gameData.getProductionFrontierList().getProductionFrontierNames()).isNotNull();
    assertThat(gameData.getProductionRuleList().getProductionRules()).isNotNull();
    assertThat(gameData.getProperties()).isNotNull();
    assertThat(gameData.getRelationshipTracker()).isNotNull();
    assertThat(gameData.getRelationshipTypeList().getAllRelationshipTypes()).isNotNull();
    assertThat(gameData.getRepairFrontierList().getRepairFrontierNames()).isNotNull();
    assertThat(gameData.getResourceList().getResources()).isNotNull();
    assertThat(gameData.getSaveGameFileName()).isNotNull();
    assertThat(gameData.getSequence().getRound()).isNotNull();
    assertThat(gameData.getSequence().getStep()).isNotNull();
    assertThat(gameData.getTechnologyFrontier().getTechs()).isNotNull();
    assertThat(gameData.getTerritoryEffectList()).isNotNull();
    assertThat(gameData.getUnits().getUnits()).isNotNull();
    assertThat(gameData.getUnitTypeList().getAllUnitTypes()).isNotNull();
  }

  /**
   * The test-XML is intentinally loaded with legacy properties and options. Here we assert that
   * those legacy values have been forward-ported to their new, non-legacy values.
   */
  private void verifyLegacyPropertiesAreUpdated(final GameState gameData) {
    assertThat(gameData.getProperties().get(Constants.TWO_HIT_BATTLESHIPS_REPAIR_END_OF_TURN))
        .isEqualTo(true);
    assertThat(gameData.getProperties().get(Constants.TWO_HIT_BATTLESHIPS_REPAIR_BEGINNING_OF_TURN))
        .isEqualTo(true);

    final var spartaTerritoryAttachment =
        (TerritoryAttachment)
            gameData
                .getMap()
                .getTerritoryOrNull("Sparta")
                .getAttachment(Constants.TERRITORY_ATTACHMENT_NAME);

    assertThat(spartaTerritoryAttachment.getVictoryCity()).isEqualTo(1);
    assertThat(spartaTerritoryAttachment.getOriginalOwner().map(GamePlayer::getName).orElse(""))
        .isEqualTo("RomanRepublic");
    assertThat(spartaTerritoryAttachment.getIsImpassable()).isTrue();

    final var romaTerritoryAttachment =
        (TerritoryAttachment)
            gameData
                .getMap()
                .getTerritoryOrNull("Roma")
                .getAttachment(Constants.TERRITORY_ATTACHMENT_NAME);

    assertThat(romaTerritoryAttachment.getVictoryCity()).isEqualTo(0);

    final var archerUnitAttachment =
        (UnitAttachment)
            gameData
                .getUnitTypeList()
                .getUnitTypeOrThrow("archer")
                .getAttachment(Constants.UNIT_ATTACHMENT_NAME);

    assertThat(archerUnitAttachment.getHitPoints())
        .as("Verify isTwoHitPoint=true is converted to hitPoints = 2")
        .isEqualTo(2);
    assertThat(archerUnitAttachment.isAirTransportable())
        .as("Verify is paratroop is converted")
        .isTrue();
    assertThat(archerUnitAttachment.isLandTransportable())
        .as("Verify isMechanized is converted")
        .isTrue();

    final var axemanUnitAttachment =
        ((UnitAttachment)
            gameData
                .getUnitTypeList()
                .getUnitTypeOrThrow("axeman")
                .getAttachment(Constants.UNIT_ATTACHMENT_NAME));

    assertThat(axemanUnitAttachment.isLandTransportable())
        .as("Verify isInfantry is converted")
        .isTrue();

    assertThat(
            ((RulesAttachment)
                    gameData
                        .getPlayerList()
                        .getPlayerId("Carthage")
                        .getAttachment("conditionAttachmentAntiRomanVictory8"))
                .getRounds())
        .isEqualTo(Map.of(1, 1, 2, 2));
  }

  @Nested
  final class DecapitalizeTest {
    @Test
    void shouldReturnValueWithFirstCharacterDecapitalized() {
      List.of(
              Tuple.of("", ""),
              Tuple.of("N", "n"),
              Tuple.of("name", "name"),
              Tuple.of("Name", "name"),
              Tuple.of("NAME", "nAME"))
          .forEach(
              t -> {
                final String value = t.getFirst();
                final String decapitalizedValue = t.getSecond();
                assertThat(GameParser.decapitalize(value))
                    .as(String.format("wrong decapitalization for '%s'", value))
                    .isEqualTo(decapitalizedValue);
              });
    }
  }
}
