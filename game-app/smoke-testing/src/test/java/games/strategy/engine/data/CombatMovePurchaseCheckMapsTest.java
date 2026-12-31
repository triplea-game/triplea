package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.framework.GameDataManager;
import games.strategy.triplea.Constants;
import games.strategy.triplea.Properties;
import games.strategy.triplea.delegate.CombatMovePurchaseCheck;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class CombatMovePurchaseCheckMapsTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "ww2v2.xml",
        "WW2v3-1941.xml",
        "WW2v5_1942_2nd.xml",
        "WW2v6_1941.xml",
        "ww2pac40.xml",
        "ww2global40.xml",
        "the_grand_war.xml",
        "Large_Middle_Earth.xml"
      })
  void findsNoReasons(final String xmlName) {
    final GameData data = GameTestUtils.loadGameData(xmlName);

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data)).isEmpty();
  }

  @Test
  void aMapThatBuysRightAfterCombatMoveGetsTheOption() {
    final GameData data = GameTestUtils.loadGameData("World_At_War.xml");

    final var option =
        data.getProperties().getEditablePropertiesByName().get(Constants.MERGE_PURCHASE_AND_MOVE);
    assertThat(option.getValue()).isEqualTo(true);
    assertThat(option.getDescription())
        .contains("Nothing in this map's rules happens between the two phases.");
  }

  @Test
  void aMapThatBuysBeforeAndAfterNonCombatMoveSaysThatBothAreMerged() {
    final GameData data = GameTestUtils.loadGameData("Civil_War.xml");

    final var option =
        data.getProperties().getEditablePropertiesByName().get(Constants.MERGE_PURCHASE_AND_MOVE);
    assertThat(option.getValue()).isEqualTo(true);
    assertThat(option.getDescription())
        .contains(
            "This map has purchases both before and after a move, and all of them are merged.");
  }

  @Test
  void aMapWithTriggersAfterNonCombatMoveSaysThatTheWindowOpensAgain() {
    final GameData data = GameTestUtils.loadGameData("iron_war.xml");

    final var option =
        data.getProperties().getEditablePropertiesByName().get(Constants.MERGE_PURCHASE_AND_MOVE);
    assertThat(option.getValue()).isEqualTo(false);
    assertThat(option.getDescription())
        .contains("Between the two phases, what you can buy can change.")
        .contains("the purchase window opens again before you pay.");
  }

  @ParameterizedTest
  @CsvSource({
    "Elemental_Forces.xml, triggerAttachmentDruid: dice can be rolled",
    "Oztea_1939_Global.xml, triggerAttachment_Battleship_Ordered_to_Vichy_Port: dice can be rolled",
    "oztea_1942.xml, triggerAttachment_Americans_War_Production_Eastern: units can be added or removed",
    "Rise_of_the_Axis.xml, Vichy_surrender_action_1: units can be added or removed",
    "Tutorial.xml, triggerAttachment065d: what you can buy can change"
  })
  void findsReasons(final String xmlName, final String reason) {
    final GameData data = GameTestUtils.loadGameData(xmlName);

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data)).contains(reason);
  }

  @Test
  void technologyIsAReasonOnlyWhenItIsOn() throws Exception {
    final GameData data = GameTestUtils.loadGameData("ww2global40.xml");
    data.getProperties()
        .getEditablePropertiesByName()
        .get(Constants.TECH_DEVELOPMENT)
        .validateAndSet(true);

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data))
        .containsExactly("UK_PacificTech: technology can be rolled");
  }

  @ParameterizedTest
  @CsvSource({
    "WW2v3-1941.xml, true, This map turns it on by default.",
    "WW2v3-1941.xml, false, This map turns it off by default.",
    "Tutorial.xml, true, 'Between the two phases, units can be added'",
    "Tutorial.xml, false, This map turns it off by default."
  })
  void theMapsOwnValueIsTheStartIfTheHostCanChangeIt(
      final String xmlName, final boolean value, final String advice, @TempDir final Path folder)
      throws Exception {
    final GameData data =
        loadWithProperty(xmlName, value, "editable=\"true\"><boolean/></property>", folder);

    assertThat(data.getProperties().getEditableProperties())
        .filteredOn(p -> p.getName().equals(Constants.MERGE_PURCHASE_AND_MOVE))
        .singleElement()
        .satisfies(
            option -> {
              assertThat(option.getValue()).isEqualTo(value);
              assertThat(option.getDescription()).contains(advice);
            });
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void theHostIsNotAskedWhenTheMapLocksIt(final boolean value, @TempDir final Path folder)
      throws Exception {
    final GameData data = loadWithProperty("WW2v3-1941.xml", value, "/>", folder);

    assertThat(data.getProperties().getEditablePropertiesByName())
        .doesNotContainKey(Constants.MERGE_PURCHASE_AND_MOVE);
    assertThat(Properties.getMergePurchaseAndMove(data.getProperties())).isEqualTo(value);
  }

  private static GameData loadWithProperty(
      final String xmlName, final boolean value, final String end, final Path folder)
      throws Exception {
    final String xml = Files.readString(Path.of("src", "test", "resources", "map-xmls", xmlName));
    final Path changed = folder.resolve(xmlName);
    Files.writeString(
        changed,
        xml.replaceFirst(
            "</propertyList>",
            "<property name=\"Merge Purchase and Move\" value=\""
                + value
                + "\" "
                + end
                + "</propertyList>"));
    return GameTestUtils.loadGameData(changed);
  }

  @Test
  void aSaveFromBeforeTheOptionGetsItTurnedOffWithTheRecommendation() throws Exception {
    final Path save =
        Path.of(
            "src",
            "test",
            "resources",
            "save-games",
            "wwii_global_2nd_edition_during_g1_politics.tsvg");
    try (InputStream input = Files.newInputStream(save)) {
      final GameData data = GameDataManager.loadGame(input).orElseThrow();

      final var option =
          data.getProperties().getEditablePropertiesByName().get(Constants.MERGE_PURCHASE_AND_MOVE);
      assertThat(option.getValue()).isEqualTo(false);
      assertThat(option.getDescription()).contains("units can be added or removed");
    }
  }
}
