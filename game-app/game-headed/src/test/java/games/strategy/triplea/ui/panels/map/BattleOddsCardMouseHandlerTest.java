package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.Territory;
import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class BattleOddsCardMouseHandlerTest {
  private final Territory manchuria = mock(Territory.class);
  private final List<Territory> opened = new ArrayList<>();
  private boolean movingUnits;
  private final BattleOddsCardMouseHandler handler =
      new BattleOddsCardMouseHandler(() -> {}, () -> movingUnits);

  BattleOddsCardMouseHandlerTest() {
    handler.setClickListener(opened::add);
    placeCard(new Point());
  }

  @Test
  void clickOnACardOpensIt() {
    assertThat(handler.mousePressed(leftButton(MouseEvent.MOUSE_PRESSED, 120, 0))).isTrue();
    assertThat(handler.mouseReleased(leftButton(MouseEvent.MOUSE_RELEASED, 120, 0))).isTrue();

    assertThat(opened).containsExactly(manchuria);
  }

  @Test
  void clickOnACardWhileMovingUnitsGoesToTheMap() {
    movingUnits = true;

    assertThat(handler.mousePressed(leftButton(MouseEvent.MOUSE_PRESSED, 120, 0))).isFalse();
    assertThat(handler.mouseReleased(leftButton(MouseEvent.MOUSE_RELEASED, 120, 0))).isFalse();

    assertThat(opened).isEmpty();
  }

  @Test
  void shiftClickOnACardGoesToTheMap() {
    final int shift = InputEvent.SHIFT_DOWN_MASK;

    assertThat(handler.mousePressed(leftButton(MouseEvent.MOUSE_PRESSED, 120, shift))).isFalse();
    assertThat(handler.mouseReleased(leftButton(MouseEvent.MOUSE_RELEASED, 120, shift))).isFalse();

    assertThat(opened).isEmpty();
  }

  @Test
  void aCardKeptOnScreenFollowsTheMouseFromWhereItIsDrawn() {
    // drawn 30 pixels left of where its territory would put it, to stay on screen
    placeCard(new Point(-30, 0));

    handler.mousePressed(leftButton(MouseEvent.MOUSE_PRESSED, 120, 0));
    handler.mouseDragged(leftButton(MouseEvent.MOUSE_DRAGGED, 110, InputEvent.BUTTON1_DOWN_MASK));

    assertThat(handler.offsetOf(manchuria)).isEqualTo(new Point(-40, 0));
  }

  private void placeCard(final Point pushedIntoView) {
    handler.setPlaced(
        List.of(
            new BattleOddsCardDrawer.PlacedCard(
                manchuria, new Rectangle(100, 100, 80, 40), pushedIntoView)));
  }

  private static MouseEvent leftButton(final int id, final int x, final int modifiers) {
    return new MouseEvent(
        mock(Component.class), id, 0, modifiers, x, 120, x, 120, 1, false, MouseEvent.BUTTON1);
  }
}
