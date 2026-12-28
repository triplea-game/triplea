package games.strategy.engine.data;

import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.attachments.TechAbilityAttachment;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.delegate.TechAdvance;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Setting one of these properties to a text adds to its value. */
class ChangeAttachmentChangeTest {
  private final GameData gameData = TestMapGameData.WW2V3_1942.getGameData();
  private final UnitAttachment armour = armour(gameData).getUnitAttachment();

  /** Does what the history window does when the player goes back, forward and back again. */
  private void undoRedoAndUndo(final Change performed) {
    gameData.performChange(performed.invert());
    gameData.performChange(performed);
    gameData.performChange(performed.invert());
  }

  private Change performChange(
      final IAttachment attachment, final String property, final String addedValue) {
    final Change change = ChangeFactory.attachmentPropertyChange(attachment, addedValue, property);
    gameData.performChange(change);
    return change;
  }

  @Test
  void listIsAsBeforeWhenItsChangeIsUndoneTwice() throws Exception {
    armour.getPropertyOrThrow("receivesAbilityWhenWith").setValue("canBlitz:infantry");
    final Change change = performChange(armour, "receivesAbilityWhenWith", "canBlitz:artillery");
    assertThat(armour.getReceivesAbilityWhenWith())
        .containsExactly("canBlitz:infantry", "canBlitz:artillery");

    undoRedoAndUndo(change);

    assertThat(armour.getReceivesAbilityWhenWith()).containsExactly("canBlitz:infantry");
  }

  @Test
  void resourcesAreAsBeforeWhenTheirChangeIsUndoneTwice() throws Exception {
    final TerritoryAttachment germany =
        TerritoryAttachment.get(territory("Germany", gameData)).orElseThrow();
    germany.getPropertyOrThrow("resources").setValue("5:techTokens");
    final Change change = performChange(germany, "resources", "7:techTokens");
    assertThat(germany.getResources().orElseThrow().getQuantity("techTokens")).isEqualTo(7);

    undoRedoAndUndo(change);

    assertThat(germany.getResources().orElseThrow().getQuantity("techTokens")).isEqualTo(5);
  }

  @Test
  void unitAbilitiesAreAsBeforeWhenTheirChangeIsUndoneTwice() throws Exception {
    final TechAbilityAttachment tech =
        TechAbilityAttachment.get(
            gameData.getTechnologyFrontier().getAdvanceByName(TechAdvance.TECH_NAME_SUPER_SUBS));
    tech.getPropertyOrThrow("unitAbilitiesGained").setValue("armour:canBlitz");
    final Change change = performChange(tech, "unitAbilitiesGained", "armour:canBombard");
    assertThat(tech.getUnitAbilitiesGained())
        .isEqualTo(Map.of(armour(gameData), Set.of("canBlitz", "canBombard")));

    undoRedoAndUndo(change);

    assertThat(tech.getUnitAbilitiesGained())
        .isEqualTo(Map.of(armour(gameData), Set.of("canBlitz")));
  }

  @Test
  void listCanBeAddedToAfterItsResetIsUndone() throws Exception {
    armour.getPropertyOrThrow("receivesAbilityWhenWith").setValue("canBlitz:infantry");
    final Change reset = ChangeFactory.attachmentPropertyReset(armour, "receivesAbilityWhenWith");
    gameData.performChange(reset);
    gameData.performChange(reset.invert());

    performChange(armour, "receivesAbilityWhenWith", "canBlitz:artillery");

    assertThat(armour.getReceivesAbilityWhenWith())
        .isEqualTo(List.of("canBlitz:infantry", "canBlitz:artillery"));
  }
}
