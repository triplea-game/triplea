package games.strategy.triplea.attachments;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import games.strategy.engine.data.GameData;
import games.strategy.triplea.xml.TestMapGameData;
import org.junit.jupiter.api.Test;

class TerritoryEffectAttachmentTest {

  /** Such a cost can be read, but adding it to the movement of a unit takes half a minute. */
  @Test
  void movementCostWithHugeExponentIsRefused() {
    final GameData data = TestMapGameData.REVISED.getGameData();
    final var attachment = new TerritoryEffectAttachment("territoryEffectAttachment", null, data);

    assertThatThrownBy(
            () ->
                attachment
                    .getPropertyOrThrow("movementCostModifier")
                    .setValue("1e100000000:infantry"))
        .hasMessage("Attachments: 1e100000000 is not a valid decimal value");
  }
}
