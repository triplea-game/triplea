package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.withSettings;

import games.strategy.engine.data.Territory;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.Die;
import games.strategy.triplea.delegate.Die.DieType;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.CardButton;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.CloseButton;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.PlacedCard;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.ScrolledLosses;
import games.strategy.triplea.ui.panels.map.BattleQuestion.AnswerKind;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockMakers;

class BattleCardControlsTest extends AbstractClientSettingTestCase {
  private final BattleCard card = newCard();
  private boolean movingUnits;
  private long now;
  private int retreats;
  private final LossSelection losses =
      mock(LossSelection.class, withSettings().mockMaker(MockMakers.INLINE));
  private final BattleStory story = new BattleStory(territory -> {});
  private final BattleCardControls handler =
      new BattleCardControls(() -> {}, () -> movingUnits, story, () -> now);

  BattleCardControlsTest() {
    handler.setPlaced(
        List.of(
            new BattleCardDrawer.PlacedCard(
                card,
                new Rectangle(100, 100, 80, 40),
                new Rectangle(100, 125, 10, 10),
                new Rectangle(170, 125, 10, 10),
                List.of(
                    new CardButton(new Rectangle(120, 105, 20, 10), "retreat", () -> retreats++)),
                List.of(),
                List.of(new ScrolledLosses(losses, 5)))));
  }

  private static BattleCard newCard() {
    return new BattleCard(
        mock(Territory.class),
        "Germans",
        "Russians",
        List.of(),
        List.of(),
        Map.of(),
        false,
        (s, units) -> 0);
  }

  @Test
  void theButtonsGoBackAndForward() {
    card.roll(
        Side.OFFENSE, null, new DiceRoll(List.of(new Die(5, 1, DieType.MISS)), 0, 0, "Germans"), 0);
    card.end("Germans win", 0);
    card.advance(5000);

    assertThat(click(105, 130, 0)).isTrue();
    assertThat(card.isHeld()).isTrue();

    assertThat(click(175, 130, 0)).isTrue();
    assertThat(card.isHeld()).isFalse();
  }

  @Test
  void arrowKeysScrollTheMapUnlessTheMouseIsOnTheCardOrItIsHeld() {
    rollTwice();
    assertThat(press(KeyEvent.VK_LEFT, 0)).as("mouse on the map").isFalse();

    handler.mouseMoved(new Point(120, 110));
    assertThat(press(KeyEvent.VK_LEFT, 0)).isTrue();
    assertThat(card.isHeld()).isTrue();
    handler.keyReleased(key(KeyEvent.VK_LEFT, 0));

    handler.mouseMoved(new Point(0, 0));
    assertThat(press(KeyEvent.VK_LEFT, InputEvent.CTRL_DOWN_MASK)).as("fast scroll").isFalse();
    movingUnits = true;
    assertThat(press(KeyEvent.VK_RIGHT, 0)).as("moving units").isFalse();
    movingUnits = false;
    assertThat(press(KeyEvent.VK_RIGHT, 0)).as("held on an earlier roll").isTrue();
    assertThat(card.isHeld()).isFalse();

    assertThat(press(KeyEvent.VK_RIGHT, 0)).as("the key is still down").isTrue();
    handler.keyReleased(key(KeyEvent.VK_RIGHT, 0));
    assertThat(press(KeyEvent.VK_RIGHT, 0)).isFalse();
  }

  @Test
  void pageUpOpensTheLatestResultWhenNoCardIsOpen() {
    final BattleCard earlier = finishedCard();
    final BattleCard later = finishedCard();
    story.setCards(List.of(earlier, later));
    handler.setPlaced(List.of());
    assertThat(press(KeyEvent.VK_PAGE_UP, 0)).as("no result on the map").isFalse();
    handler.keyReleased(key(KeyEvent.VK_PAGE_UP, 0));

    handler.setPlaced(List.of(badge(earlier), badge(later)));
    movingUnits = true;
    assertThat(press(KeyEvent.VK_PAGE_UP, 0)).as("moving units").isFalse();
    handler.keyReleased(key(KeyEvent.VK_PAGE_UP, 0));
    movingUnits = false;

    tap(KeyEvent.VK_PAGE_UP, 0);
    assertThat(story.getLookedAt()).contains(later);

    tap(KeyEvent.VK_PAGE_UP, 0);
    assertThat(story.getLookedAt()).contains(earlier);
  }

  private static BattleCard finishedCard() {
    final BattleCard finished = newCard();
    roll(finished);
    finished.keep();
    finished.end("Germans win", 0);
    finished.advance(60_000);
    return finished;
  }

  private static PlacedCard badge(final BattleCard card) {
    return new PlacedCard(
        card,
        new Rectangle(300, 100, 80, 20),
        new Rectangle(),
        new Rectangle(),
        List.of(),
        List.of(),
        List.of());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void shiftAndAnArrowGoOnToTheNextBattleOnlyWhenChosen(final boolean chosen) {
    ClientSetting.stepAcrossBattles.setValue(chosen);
    final BattleCard earlier = finishedCard();
    final BattleCard later = finishedCard();
    story.setCards(List.of(earlier, later));
    story.open(earlier, now);

    tap(KeyEvent.VK_RIGHT, 0);
    assertThat(story.getLookedAt()).as("without shift").contains(earlier);
    tap(KeyEvent.VK_RIGHT, InputEvent.SHIFT_DOWN_MASK);

    assertThat(story.getLookedAt()).contains(chosen ? later : earlier);
  }

  @Test
  void pageUpAndDownGoToOtherBattles() {
    final BattleCard finished = newCard();
    roll(finished);
    finished.keep();
    finished.end("Germans win", 0);
    finished.advance(60_000);
    rollTwice();
    story.setCards(List.of(finished, card));

    handler.mouseMoved(new Point(120, 110));
    assertThat(press(KeyEvent.VK_LEFT, InputEvent.CTRL_DOWN_MASK)).as("fast scroll").isFalse();
    tap(KeyEvent.VK_PAGE_UP, 0);
    assertThat(finished.isAtOpening()).isTrue();
    assertThat(story.getLookedAt()).contains(finished);

    tap(KeyEvent.VK_PAGE_DOWN, 0);
    assertThat(finished.isBadge()).isTrue();
    assertThat(card.isAtOpening()).isTrue();
  }

  @Test
  void theWheelOnTheCardScrollsItsUnitsInsteadOfTheMap() {
    assertThat(handler.mouseWheelMoved(wheel(50, 50, 0))).as("on the map").isFalse();
    assertThat(handler.mouseWheelMoved(wheel(120, 110, InputEvent.CTRL_DOWN_MASK)))
        .as("zoom")
        .isFalse();
    verify(losses, never()).setFirstLine(anyInt());

    assertThat(handler.mouseWheelMoved(wheel(120, 110, 0))).isTrue();
    verify(losses).setFirstLine(1);
  }

  @Test
  void theCardIsDraggedByAnyPartThatIsNoButton() {
    drag(125, 110, 160, 150);
    assertThat(retreats).isZero();
    assertThat(locationOnScreen()).as("dragged by a button").isEqualTo(PLACED_BY_ITSELF);

    drag(150, 110, 152, 111);
    assertThat(locationOnScreen()).as("a shaky click").isEqualTo(PLACED_BY_ITSELF);

    drag(150, 110, 180, 90);
    assertThat(locationOnScreen())
        .as("the card was drawn at 100, 100")
        .isEqualTo(new Point(130, 80));
  }

  private static final Point PLACED_BY_ITSELF = new Point(84, 40);

  private Point locationOnScreen() {
    final Rectangle fight = new Rectangle(0, 0, 50, 100);
    return handler
        .spotOf(card)
        .place(
            new Dimension(80, 40),
            10,
            new BattleCardSpot.Fight(fight, List.of(fight), new Point()),
            new Point(25, 50),
            UnaryOperator.identity())
        .getLocation();
  }

  private void drag(final int fromX, final int fromY, final int toX, final int toY) {
    locationOnScreen();
    handler.mousePressed(event(MouseEvent.MOUSE_PRESSED, fromX, fromY, 0));
    handler.mouseDragged(event(MouseEvent.MOUSE_DRAGGED, toX, toY, 0));
    locationOnScreen();
    assertThat(handler.mouseReleased(event(MouseEvent.MOUSE_RELEASED, toX, toY, 0))).isTrue();
  }

  private static MouseWheelEvent wheel(final int x, final int y, final int modifiers) {
    return new MouseWheelEvent(
        mock(Component.class),
        MouseEvent.MOUSE_WHEEL,
        0,
        modifiers,
        x,
        y,
        0,
        false,
        MouseWheelEvent.WHEEL_UNIT_SCROLL,
        3,
        1);
  }

  @ParameterizedTest
  @ValueSource(ints = {KeyEvent.VK_ENTER, KeyEvent.VK_SPACE})
  void enterAndSpacePressTheMainButtonOncePerPress(final int keyCode) {
    askToGoOn("first");
    now += 1000;
    assertThat(press(keyCode, 0)).isTrue();
    askToGoOn("second");
    now += 1000;
    assertThat(press(keyCode, 0)).isTrue();
    assertThat(answers).as("the key is still down").containsExactly("first");

    handler.keyReleased(key(keyCode, 0));
    press(keyCode, 0);
    assertThat(answers).containsExactly("first", "second");
  }

  @Test
  void spacePressesTheMainButtonWhicheverIsHighlighted() {
    askToGoOn("continue");
    now += 1000;
    tap(KeyEvent.VK_TAB, 0);
    assertThat(handler.getHighlighted().orElseThrow().key())
        .isNotEqualTo(
            new BattleCardDrawer.AnswerButton(
                card.getOpenQuestion().orElseThrow().getSuggestedAnswer()));

    tap(KeyEvent.VK_SPACE, 0);

    assertThat(answers).containsExactly("continue");
  }

  @Test
  void spaceDoesNothingAtTheRetreatQuestionButIsKeptFromTheMap() {
    ask("fight on");
    now += 1000;

    assertThat(press(KeyEvent.VK_SPACE, 0)).isTrue();
    assertThat(answers).isEmpty();

    tap(KeyEvent.VK_ENTER, 0);
    assertThat(answers).containsExactly("fight on");
  }

  @Test
  void aKeyThatWasDownBeforeTheQuestionDoesNotAnswerIt() {
    assertThat(press(KeyEvent.VK_ENTER, 0)).as("no question").isFalse();
    ask("fight on");
    now += 1000;

    press(KeyEvent.VK_ENTER, 0);

    assertThat(answers).isEmpty();
  }

  @Test
  void aSecondQuickPressDoesNotAnswerTheNextQuestion() {
    ask("first");
    now += 1000;
    tap(KeyEvent.VK_ENTER, 0);
    ask("second");
    now += 100;
    tap(KeyEvent.VK_ENTER, 0);
    tap(KeyEvent.VK_SPACE, 0);
    assertThat(answers).containsExactly("first");

    now += BattleCardControls.NEW_ANSWER_WAITS_MS;
    tap(KeyEvent.VK_ENTER, 0);
    assertThat(answers).containsExactly("first", "second");
  }

  @Test
  void tabMovesToTheOtherButtonsAndTheNextQuestionStartsAtItsMainButton() {
    ask("first");
    now += 1000;
    tap(KeyEvent.VK_TAB, 0);
    tap(KeyEvent.VK_ENTER, 0);
    assertThat(answers).as("wraps around from the last button").containsExactly("retreat");

    ask("second");
    now += 1000;
    tap(KeyEvent.VK_TAB, 0);
    tap(KeyEvent.VK_TAB, InputEvent.SHIFT_DOWN_MASK);
    tap(KeyEvent.VK_ENTER, 0);
    assertThat(answers).containsExactly("retreat", "second");

    ask("third");
    now += 1000;
    tap(KeyEvent.VK_ENTER, 0);
    assertThat(answers).containsExactly("retreat", "second", "third");
  }

  @Test
  void enterPressesNothingOnceTheHighlightedButtonIsScrolledAway() {
    ask("fight on");
    now += 1000;
    tap(KeyEvent.VK_TAB, 0);
    final PlacedCard placed = handler.getPlaced().getFirst();
    final CardButton main = placed.buttons().getLast();
    handler.setPlaced(
        List.of(
            withButtons(
                List.of(
                    new CardButton(
                        new Rectangle(1, 1),
                        new BattleCardDrawer.ScrollButton(null, true),
                        () -> answers.add("scrolled")),
                    main))));

    tap(KeyEvent.VK_ENTER, 0);
    assertThat(answers).isEmpty();

    tap(KeyEvent.VK_TAB, 0);
    assertThat(handler.getHighlighted()).contains(main);
    tap(KeyEvent.VK_TAB, 0);
    assertThat(handler.getHighlighted()).as("scrolling takes the wheel").contains(main);
  }

  @Test
  void aKeyThatWasDownWhenAPopupClosedAnswersNothing() {
    ask("fight on");
    now += 5000;
    handler.focusLost();
    handler.focusGained();
    now += 500;
    press(KeyEvent.VK_ENTER, 0);
    now += 1000;
    press(KeyEvent.VK_ENTER, 0);
    assertThat(answers).isEmpty();

    handler.keyReleased(key(KeyEvent.VK_ENTER, 0));
    press(KeyEvent.VK_ENTER, 0);
    assertThat(answers).containsExactly("fight on");
  }

  @Test
  void keysWithModifiersAndThoseWithoutAQuestionAreNotForTheCard() {
    assertThat(press(KeyEvent.VK_TAB, 0)).isFalse();
    ask("fight on");
    now += 1000;

    assertThat(press(KeyEvent.VK_ENTER, InputEvent.CTRL_DOWN_MASK)).as("ends the turn").isFalse();
    movingUnits = true;
    handler.keyReleased(key(KeyEvent.VK_ENTER, 0));
    assertThat(press(KeyEvent.VK_ENTER, 0)).as("moving units").isFalse();
    assertThat(answers).isEmpty();
  }

  @Test
  void theEndKeyGoesFromAnyEarlierRollToTheQuestion() {
    rollTwice();
    rollTwice();
    now += 5000;
    card.advance(now);
    ask("fight on");
    tap(KeyEvent.VK_LEFT, 0);
    tap(KeyEvent.VK_LEFT, 0);
    assertThat(card.isHeld()).isTrue();

    assertThat(press(KeyEvent.VK_END, 0)).isTrue();

    assertThat(card.isHeld()).isFalse();
    assertThat(answers).isEmpty();
  }

  @Test
  void arrowKeysLookBackWithoutTheMouseWhileTheCardAsks() {
    rollTwice();
    now += 5000;
    card.advance(now);
    ask("fight on");

    assertThat(press(KeyEvent.VK_LEFT, 0)).isTrue();
    assertThat(card.isHeld()).isTrue();
    now += 1000;
    assertThat(press(KeyEvent.VK_SPACE, 0)).isTrue();
    assertThat(card.isHeld()).isTrue();
    assertThat(answers).as("an earlier roll has nothing to answer").isEmpty();

    press(KeyEvent.VK_RIGHT, 0);
    assertThat(card.isHeld()).isFalse();
    tap(KeyEvent.VK_ENTER, 0);
    assertThat(answers).containsExactly("fight on");
  }

  @Test
  void enterGoesFromAnEarlierRollToTheNewestAndOnlyThenAnswers() {
    rollTwice();
    rollTwice();
    now += 5000;
    card.advance(now);
    ask("fight on");
    now += 1000;
    tap(KeyEvent.VK_LEFT, 0);
    tap(KeyEvent.VK_LEFT, 0);

    assertThat(press(KeyEvent.VK_ENTER, 0)).isTrue();
    assertThat(card.isHeld()).isFalse();
    press(KeyEvent.VK_ENTER, 0);
    assertThat(answers).as("the key is still down").isEmpty();

    handler.keyReleased(key(KeyEvent.VK_ENTER, 0));
    press(KeyEvent.VK_ENTER, 0);
    assertThat(answers).containsExactly("fight on");
  }

  @Test
  void enterAlsoGoesToTheNewestRollOfAFinishedBattle() {
    rollTwice();
    card.end("Germans win", 0);
    now += 60_000;
    card.advance(now);
    if (card.isBadge()) {
      card.openAgain();
    }
    card.goBack(now);
    assertThat(card.isHeld()).isTrue();

    assertThat(press(KeyEvent.VK_ENTER, 0)).isTrue();

    assertThat(card.isHeld()).isFalse();
  }

  private final List<String> answers = new ArrayList<>();

  private void ask(final String name) {
    ask(name, AnswerKind.LEAVE, "retreat");
  }

  private void askToGoOn(final String name) {
    ask(name, AnswerKind.FIGHT_TO_THE_END, "fight to the end");
  }

  private void ask(final String name, final AnswerKind otherKind, final String other) {
    final BattleQuestion question =
        BattleQuestion.builder()
            .side(Side.OFFENSE)
            .answer(new BattleQuestion.Answer("Other", otherKind, () -> answers.add(other)))
            .answer(new BattleQuestion.Answer("Fight on", AnswerKind.MAIN, () -> answers.add(name)))
            .build();
    card.ask(question, now);
    handler.setPlaced(
        List.of(
            withButtons(
                question.getAnswers().stream()
                    .map(
                        answer ->
                            new CardButton(
                                new Rectangle(120, 105, 20, 10),
                                new BattleCardDrawer.AnswerButton(answer),
                                () -> card.answer(question, answer, now)))
                    .toList())));
  }

  private PlacedCard withButtons(final List<CardButton> buttons) {
    return new PlacedCard(
        card,
        new Rectangle(100, 100, 80, 40),
        new Rectangle(),
        new Rectangle(),
        buttons,
        List.of(),
        List.of());
  }

  private void tap(final int keyCode, final int modifiers) {
    press(keyCode, modifiers);
    handler.keyReleased(key(keyCode, modifiers));
  }

  private void rollTwice() {
    for (final Side side : Side.values()) {
      card.roll(side, null, new DiceRoll(List.of(new Die(5, 1, DieType.MISS)), 0, 0, ""), 0);
    }
  }

  private boolean press(final int keyCode, final int modifiers) {
    return handler.keyPressed(key(keyCode, modifiers));
  }

  private static KeyEvent key(final int keyCode, final int modifiers) {
    return new KeyEvent(
        mock(Component.class),
        KeyEvent.KEY_PRESSED,
        0,
        modifiers,
        keyCode,
        KeyEvent.CHAR_UNDEFINED);
  }

  @Test
  void aButtonIsOnlyPressedByAFullClickOnIt() {
    click(125, 110, 0);
    assertThat(retreats).isEqualTo(1);

    handler.mousePressed(event(MouseEvent.MOUSE_PRESSED, 105, 110, 0));
    handler.mouseReleased(event(MouseEvent.MOUSE_RELEASED, 125, 110, 0));
    assertThat(retreats).as("the question came up under the mouse").isEqualTo(1);
  }

  @Test
  void theSecondClickOfADoubleClickDoesNotAnswerTheNextQuestion() {
    final List<String> answers = new ArrayList<>();
    placeAnswer("continue", answers);
    now = 1000;
    click(125, 110, 0);
    placeAnswer("retreat", answers);
    now = 1200;
    assertThat(click(125, 110, 0)).as("the map does not get it either").isTrue();
    assertThat(answers).containsExactly("continue");

    now = 1000 + BattleCardControls.NEW_ANSWER_WAITS_MS;
    placeAnswer("retreat", answers);
    click(125, 110, 0);
    assertThat(answers).containsExactly("continue", "retreat");
  }

  private void placeAnswer(final String answer, final List<String> answers) {
    handler.setPlaced(
        List.of(
            new BattleCardDrawer.PlacedCard(
                card,
                new Rectangle(100, 100, 80, 40),
                new Rectangle(),
                new Rectangle(),
                List.of(
                    new CardButton(
                        new Rectangle(120, 105, 20, 10),
                        new BattleCardDrawer.AnswerButton(answer),
                        () -> answers.add(answer))),
                List.of(),
                List.of())));
  }

  @Test
  void onlyClicksBesideTheCardOrWhileMovingUnitsGoToTheMap() {
    assertThat(click(90, 0)).as("beside the card").isFalse();
    assertThat(click(120, InputEvent.SHIFT_DOWN_MASK)).as("on the card").isTrue();
    assertThat(handler.mousePressed(rightButton(MouseEvent.MOUSE_PRESSED))).isTrue();
    assertThat(handler.mouseDragged(rightButton(MouseEvent.MOUSE_DRAGGED))).as("pans").isFalse();
    assertThat(handler.mouseReleased(rightButton(MouseEvent.MOUSE_RELEASED))).isTrue();
    assertThat(click(120, 0)).as("on the card").isTrue();
    movingUnits = true;
    assertThat(click(120, 0)).as("moving units").isFalse();
  }

  @Test
  void theMouseKeepsAnEndedCardFromFading() {
    card.end("Germans win", 0);
    handler.mouseMoved(new Point(120, 110));
    card.advance(60_000);
    assertThat(card.isGone(60_000)).isFalse();

    handler.mouseMoved(new Point(0, 0));
    card.advance(70_000);
    assertThat(card.isGone(70_000)).isTrue();
  }

  @Test
  void aClickOpensAFinishedBattleAndOnlyItsRowOrEscapeClosesIt() {
    card.roll(Side.OFFENSE, null, new DiceRoll(List.of(new Die(5, 1, DieType.MISS)), 0, 0, ""), 0);
    card.keep();
    card.end("Germans win", 0);
    card.advance(60_000);
    assertThat(card.isBadge()).isTrue();

    click(120, 0);
    assertThat(card.isOpenedAgain()).isTrue();
    handler.setPlaced(
        List.of(
            withButtons(
                List.of(
                    new CardButton(
                        new Rectangle(100, 100, 10, 10), new CloseButton(card), card::close)))));
    click(150, 0);
    assertThat(card.isOpenedAgain()).as("a click beside the row").isTrue();
    drag(105, 105, 125, 125);
    assertThat(card.isOpenedAgain()).as("dragged by the row").isTrue();
    click(105, 105, 0);
    assertThat(card.isBadge()).isTrue();

    click(120, 0);
    assertThat(press(KeyEvent.VK_ESCAPE, 0)).isTrue();
    assertThat(card.isBadge()).isTrue();
    assertThat(press(KeyEvent.VK_ESCAPE, 0)).as("cancels a move").isFalse();
  }

  @ParameterizedTest
  @ValueSource(ints = {KeyEvent.VK_ENTER, KeyEvent.VK_SPACE, KeyEvent.VK_ESCAPE})
  void keysCloseTheResultOfABattle(final int keyCode) {
    card.keep();
    card.end("Germans win", 0);
    final BattleQuestion.Answer close =
        new BattleQuestion.Answer("Close", AnswerKind.MAIN, card::close);
    final BattleQuestion question = BattleQuestion.builder().answer(close).build();
    card.askToClose(question, 0);
    handler.setPlaced(
        List.of(
            withButtons(
                List.of(
                    new CardButton(
                        new Rectangle(100, 100, 10, 10),
                        new BattleCardDrawer.AnswerButton(close),
                        () -> card.answer(question, close, now))))));
    now = 60_000;

    assertThat(press(keyCode, 0)).isTrue();

    assertThat(card.isBadge()).isTrue();
  }

  @Test
  void draggingAFinishedBattleDoesNotOpenIt() {
    card.keep();
    card.end("Germans win", 0);
    card.advance(60_000);

    handler.mousePressed(event(MouseEvent.MOUSE_PRESSED, 150, 110, 0));
    handler.mouseDragged(event(MouseEvent.MOUSE_DRAGGED, 200, 90, 0));
    handler.mouseReleased(event(MouseEvent.MOUSE_RELEASED, 200, 90, 0));

    assertThat(card.isBadge()).isTrue();
    final Rectangle fight = new Rectangle(300, 300, 40, 40);
    final Dimension row = new Dimension(80, 20);
    final Dimension viewport = new Dimension(1000, 800);
    final Rectangle before = new BattleCardSpot().placeRow(row, fight, viewport);
    assertThat(handler.spotOf(card).placeRow(row, fight, viewport))
        .isEqualTo(new Rectangle(before.x + 50, before.y - 20, 80, 20));
  }

  @Test
  void aRowDraggedPastTheEdgeComesBackAtOnce() {
    final Rectangle fight = new Rectangle(300, 100, 40, 40);
    final Dimension size = new Dimension(80, 20);
    final Dimension viewport = new Dimension(1000, 800);
    final BattleCardSpot spot = new BattleCardSpot();
    spot.placeRow(size, fight, viewport);
    spot.holdRow();
    spot.dragRow(0, -500);
    final Rectangle atEdge = spot.placeRow(size, fight, viewport);
    spot.letGo();
    assertThat(spot.placeRow(size, fight, viewport)).isEqualTo(atEdge);

    spot.holdRow();
    spot.dragRow(0, 10);

    assertThat(spot.placeRow(size, fight, viewport).y).isEqualTo(atEdge.y + 10);
  }

  @Test
  void aFinishedBattleThatIsOpenLeavesTheArrowKeysToTheOneThatAsks() {
    final BattleCard finished = newCard();
    roll(finished);
    finished.keep();
    finished.end("Germans win", 0);
    finished.advance(60_000);
    finished.openAgain();
    roll(card);
    roll(card);
    card.advance(5000);
    now = 5000;
    ask("fight on");
    handler.setPlaced(
        List.of(
            new PlacedCard(
                finished,
                new Rectangle(500, 500, 80, 40),
                new Rectangle(),
                new Rectangle(),
                List.of(),
                List.of(),
                List.of()),
            withButtons(List.of())));

    assertThat(press(KeyEvent.VK_LEFT, 0)).isTrue();

    assertThat(card.isHeld()).isTrue();
  }

  @Test
  void spaceSkipsABattleBetweenOthersOncePerPress() {
    final AtomicInteger skipped = new AtomicInteger();
    card.watch(skipped::incrementAndGet);
    rollTwice();
    story.setCards(List.of(card));

    assertThat(press(KeyEvent.VK_SPACE, 0)).isTrue();
    assertThat(press(KeyEvent.VK_SPACE, 0)).as("the key is still down").isTrue();
    assertThat(skipped).hasValue(1);
  }

  @Test
  void arrowKeysLookBackThroughABattleBetweenOthersWithoutTheMouse() {
    card.watch(() -> {});
    rollTwice();
    story.setCards(List.of(card));

    tap(KeyEvent.VK_LEFT, 0);
    assertThat(card.isHeld()).isTrue();

    tap(KeyEvent.VK_ENTER, 0);
    assertThat(card.isHeld()).isFalse();
  }

  @Test
  void enterReturnsToTheQuestionBeforeItAnswers() {
    final BattleCard finished = newCard();
    roll(finished);
    finished.keep();
    finished.end("Germans win", 0);
    finished.advance(60_000);
    roll(card);
    card.advance(5000);
    now = 5000;
    ask("fight on");
    now += 1000;
    story.setCards(List.of(finished, card));

    story.open(finished, now);
    tap(KeyEvent.VK_LEFT, 0);
    assertThat(finished.isHeld()).isTrue();
    assertThat(card.isHeld()).as("the keys go to the battle that was opened").isFalse();

    tap(KeyEvent.VK_ENTER, 0);
    tap(KeyEvent.VK_ENTER, 0);
    assertThat(finished.isHeld()).isFalse();
    assertThat(finished.isOpenedAgain()).as("only closing folds it").isTrue();
    assertThat(answers).isEmpty();

    finished.close();
    tap(KeyEvent.VK_ENTER, 0);
    assertThat(answers).containsExactly("fight on");
  }

  private static void roll(final BattleCard card) {
    card.roll(
        Side.OFFENSE, null, new DiceRoll(List.of(new Die(5, 1, DieType.MISS)), 0, 0, "Germans"), 0);
  }

  private boolean click(final int x, final int modifiers) {
    return click(x, 110, modifiers);
  }

  private boolean click(final int x, final int y, final int modifiers) {
    final boolean pressed = handler.mousePressed(event(MouseEvent.MOUSE_PRESSED, x, y, modifiers));
    assertThat(handler.mouseReleased(event(MouseEvent.MOUSE_RELEASED, x, y, modifiers)))
        .isEqualTo(pressed);
    return pressed;
  }

  private static MouseEvent rightButton(final int id) {
    return new MouseEvent(
        mock(Component.class), id, 0, 0, 120, 110, 120, 110, 1, false, MouseEvent.BUTTON3);
  }

  @ParameterizedTest
  @CsvSource({"1,3,1,3", "1,3,3,1", "3,1,1,3", "3,1,3,1"})
  void twoButtonsAtOnceOnACardDoNotReachTheMap(
      final int down1, final int down2, final int up1, final int up2) {
    assertThat(handler.mousePressed(button(MouseEvent.MOUSE_PRESSED, 150, down1))).isTrue();
    assertThat(handler.mousePressed(button(MouseEvent.MOUSE_PRESSED, 150, down2))).isTrue();
    assertThat(handler.mouseReleased(button(MouseEvent.MOUSE_RELEASED, 150, up1))).isTrue();
    assertThat(handler.mouseReleased(button(MouseEvent.MOUSE_RELEASED, 150, up2))).isTrue();

    assertThat(handler.mousePressed(button(MouseEvent.MOUSE_PRESSED, 10, down1))).isFalse();
    assertThat(handler.mouseReleased(button(MouseEvent.MOUSE_RELEASED, 10, down1))).isFalse();
  }

  private static MouseEvent button(final int id, final int x, final int button) {
    return new MouseEvent(mock(Component.class), id, 0, 0, x, 110, x, 110, 1, false, button);
  }

  private static MouseEvent event(final int id, final int x, final int y, final int modifiers) {
    return new MouseEvent(
        mock(Component.class), id, 0, modifiers, x, y, x, y, 1, false, MouseEvent.BUTTON1);
  }
}
