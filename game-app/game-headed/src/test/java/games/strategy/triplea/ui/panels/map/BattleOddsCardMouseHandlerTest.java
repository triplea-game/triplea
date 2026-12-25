package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.Territory;
import java.awt.Component;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class BattleOddsCardMouseHandlerTest {
  private final Territory manchuria = mock(Territory.class);
  private final List<Territory> opened = new ArrayList<>();
  private boolean movingUnits;
  private final BattleOddsCardMouseHandler handler =
      new BattleOddsCardMouseHandler(() -> movingUnits);

  BattleOddsCardMouseHandlerTest() {
    handler.setClickListener(opened::add);
    handler.setPlaced(
        List.of(new BattleOddsCardDrawer.PlacedCard(manchuria, new Rectangle(100, 100, 80, 40))));
  }

  @Test
  void clickOnACardOpensIt() {
    assertThat(handler.mousePressed(leftButton(MouseEvent.MOUSE_PRESSED))).isTrue();
    assertThat(handler.mouseReleased(leftButton(MouseEvent.MOUSE_RELEASED))).isTrue();

    assertThat(opened).containsExactly(manchuria);
  }

  @Test
  void clickOnACardWhileMovingUnitsGoesToTheMap() {
    movingUnits = true;

    assertThat(handler.mousePressed(leftButton(MouseEvent.MOUSE_PRESSED))).isFalse();
    assertThat(handler.mouseReleased(leftButton(MouseEvent.MOUSE_RELEASED))).isFalse();

    assertThat(opened).isEmpty();
  }

  private static MouseEvent leftButton(final int id) {
    return new MouseEvent(
        mock(Component.class), id, 0, 0, 120, 120, 120, 120, 1, false, MouseEvent.BUTTON1);
  }
}
