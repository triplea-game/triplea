package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.Territory;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.Option;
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
  private final List<Option> optionsClicked = new ArrayList<>();
  private boolean movingUnits;
  private final BattleOddsCardMouseHandler handler =
      new BattleOddsCardMouseHandler(() -> {}, () -> movingUnits);

  BattleOddsCardMouseHandlerTest() {
    handler.setClickListener(opened::add);
    handler.setOptionListener((card, option) -> optionsClicked.add(option));
    placeCard(new Point());
  }

  @Test
  void clickOnACardOpensIt() {
    assertThat(handler.mousePressed(leftButton(MouseEvent.MOUSE_PRESSED, 120, 0))).isTrue();
    assertThat(handler.mouseReleased(leftButton(MouseEvent.MOUSE_RELEASED, 120, 0))).isTrue();

    assertThat(opened).containsExactly(manchuria);
  }

  @Test
  void clickOnTheArrowExpandsTheCardAndAgainCollapsesIt() {
    click(170, 105);
    assertThat(handler.isExpanded(manchuria)).isTrue();

    click(170, 105);
    assertThat(handler.isExpanded(manchuria)).isFalse();
    assertThat(opened).isEmpty();
  }

  @Test
  void clickOnAnOptionRowChangesTheOptionInsteadOfOpeningTheCard() {
    click(120, 155);

    assertThat(optionsClicked).containsExactly(Option.RETREAT_WHEN_ONLY_AIR_LEFT);
    assertThat(opened).isEmpty();
  }

  @Test
  void anExpandedCardIsForgottenWithItsBattle() {
    click(170, 105);

    handler.forgetOffsetsExcept(List.of());

    assertThat(handler.isExpanded(manchuria)).isFalse();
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
                manchuria,
                new Rectangle(100, 100, 80, 70),
                pushedIntoView,
                new Rectangle(162, 100, 18, 15),
                List.of(
                    new BattleOddsCardDrawer.OptionRow(
                        Option.RETREAT_WHEN_ONLY_AIR_LEFT, new Rectangle(100, 150, 80, 14))))));
  }

  private void click(final int x, final int y) {
    handler.mousePressed(leftButtonAt(MouseEvent.MOUSE_PRESSED, x, y));
    handler.mouseReleased(leftButtonAt(MouseEvent.MOUSE_RELEASED, x, y));
  }

  private static MouseEvent leftButtonAt(final int id, final int x, final int y) {
    return new MouseEvent(
        mock(Component.class), id, 0, 0, x, y, x, y, 1, false, MouseEvent.BUTTON1);
  }

  private static MouseEvent leftButton(final int id, final int x, final int modifiers) {
    return new MouseEvent(
        mock(Component.class), id, 0, modifiers, x, 120, x, 120, 1, false, MouseEvent.BUTTON1);
  }
}
