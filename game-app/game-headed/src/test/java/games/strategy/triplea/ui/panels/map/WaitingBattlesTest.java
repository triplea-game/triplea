package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import java.awt.Component;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.junit.jupiter.api.Test;

class WaitingBattlesTest {
  private final Territory near = territory("Belorussia");
  private final Territory far = territory("Egypt");
  private final Territory sea = territory("5 Sea Zone");
  private final Territory landing = territory("Karelia");
  private final Map<Territory, Integer> places = Map.of(landing, 0, near, 10, sea, 20, far, 90);
  private final List<Territory> shown = new ArrayList<>();
  private final List<Territory> fought = new ArrayList<>();
  private boolean playsInARow;
  private long now = 10_000;
  private final WaitingBattles waiting =
      new WaitingBattles(
          shown::add,
          (from, to) -> Math.abs(places.get(from) - places.get(to)),
          () -> playsInARow,
          () -> now);

  @Test
  void aClickStartsABattleThatIsReady() {
    choose(false, ready(near), ready(far));

    waiting.clicked(far);

    assertThat(fought).containsExactly(far);
  }

  @Test
  void aClickOnABattleThatHasToWaitDoesNothingElse() {
    choose(false, ready(sea), battle(landing, BattleType.NORMAL, sea));

    waiting.clicked(landing);

    assertThat(fought).isEmpty();
    assertThat(look(landing).canStart()).isFalse();
  }

  @Test
  void noneCanBeStartedWhileABattleIsFought() {
    choose(false, ready(near), ready(far));
    waiting.started(near, BattleType.NORMAL);
    now += 5000;

    waiting.clicked(far);
    assertThat(press(KeyEvent.VK_ENTER)).isFalse();

    assertThat(fought).isEmpty();
    assertThat(waiting.getTerritories()).containsExactly(far);
    assertThat(look(far).canStart()).isFalse();
  }

  @Test
  void nobodyHereStartsTheBattlesOfOthers() {
    playsInARow = true;
    waiting.showOfOthers(
        List.of(
            WaitingBattle.startedElsewhere(near, List.of(), List.of()),
            WaitingBattle.startedElsewhere(far, List.of(), List.of())));
    now += 5000;

    waiting.clicked(near);
    assertThat(press(KeyEvent.VK_ENTER)).isFalse();
    startWhenDue();

    assertThat(waiting.getTerritories()).containsExactly(near, far);
    assertThat(fought).isEmpty();
    assertThat(shown).as("the map stays where it is").isEmpty();
  }

  @Test
  void playedInARowEachBattleStartsAWhileAfterTheLastOne() {
    playsInARow = true;
    choose(false, ready(near), ready(far), ready(sea));
    startWhenDue();
    assertThat(fought).as("the player starts the first one").isEmpty();
    assertThat(shown).isEmpty();
    waiting.started(near, BattleType.NORMAL);

    choose(true, ready(far), ready(sea));
    startWhenDue();
    assertThat(fought).as("the last battle is still open").isEmpty();
    waiting.lastBattleGone();
    showResult();
    assertThat(fought).isEmpty();
    startWhenDue();
    assertThat(fought).containsExactly(sea);
    waiting.started(sea, BattleType.NORMAL);

    choose(false, ready(far));
    startWhenDue();
    assertThat(fought).containsExactly(sea, far);
    assertThat(shown).containsExactly(sea, far);
  }

  @Test
  void aRefusedBattleDoesNotStartByItselfAgain() {
    playsInARow = true;
    choose(false, ready(near));
    waiting.started(near, BattleType.NORMAL);

    choose(false, ready(near));
    startWhenDue();

    assertThat(waiting.isGoingOnByItself()).isFalse();
    assertThat(fought).isEmpty();
  }

  @Test
  void nothingStartsOncePlayingInARowIsTurnedOff() {
    playsInARow = true;
    choose(false, ready(near), ready(far));
    waiting.started(near, BattleType.NORMAL);
    choose(false, ready(far));

    playsInARow = false;
    startWhenDue();

    assertThat(fought).isEmpty();
  }

  private void startWhenDue() {
    now += WaitingBattles.STARTS_BY_ITSELF_MS;
    waiting.goOnWhenDue();
  }

  private void showResult() {
    now += WaitingBattles.RESULT_SHOWN_MS;
    waiting.goOnWhenDue();
  }

  @Test
  void theMapMovesOnToTheNearestBattleThatIsReady() {
    playsInARow = true;
    choose(false, ready(near), ready(far), ready(sea));
    waiting.started(near, BattleType.NORMAL);

    choose(false, ready(far), ready(sea), battle(landing, BattleType.NORMAL, sea));

    assertThat(shown).containsExactly(sea);
    assertThat(waiting.getBattles())
        .extracting(WaitingBattle::territory)
        .containsExactly(far, landing, sea);
    assertThat(look(sea).next()).isTrue();
    assertThat(look(far).next()).isFalse();
    assertThat(fought).isEmpty();
  }

  @Test
  void aBattleThatWasRefusedIsNotOfferedFirstAgain() {
    playsInARow = true;
    choose(false, ready(near), ready(far));
    waiting.started(near, BattleType.NORMAL);

    choose(false, ready(near), ready(far));

    assertThat(shown).containsExactly(far);
  }

  @Test
  void theGroundBattleFollowsTheAirBattleInTheSameTerritory() {
    playsInARow = true;
    choose(false, battle(near, BattleType.AIR_BATTLE, null), ready(sea));
    waiting.started(near, BattleType.AIR_BATTLE);

    choose(false, ready(near), ready(sea));

    assertThat(shown).containsExactly(near);
  }

  @Test
  void theMapStaysWhileTheLastBattleIsStillShown() {
    playsInARow = true;
    waiting.started(sea, BattleType.NORMAL);
    choose(true, ready(near), ready(far));

    assertThat(shown).isEmpty();
    assertThat(look(near).next()).isFalse();

    waiting.lastBattleGone();
    now += WaitingBattles.RESULT_SHOWN_MS - 1;
    waiting.lastBattleGone();
    waiting.goOnWhenDue();
    assertThat(shown).as("the result of the last battle just showed up").isEmpty();
    assertThat(waiting.isGoingOnByItself()).isTrue();

    now++;
    waiting.goOnWhenDue();
    assertThat(shown).containsExactly(near);
  }

  @Test
  void theResultAlsoStaysWhenTheNextBattlesAreKnownLater() {
    playsInARow = true;
    waiting.started(sea, BattleType.NORMAL);
    waiting.lastBattleGone();
    now += WaitingBattles.RESULT_SHOWN_MS / 2;

    choose(false, ready(near), ready(far));
    assertThat(shown).isEmpty();

    now += WaitingBattles.RESULT_SHOWN_MS / 2;
    waiting.goOnWhenDue();
    assertThat(shown).containsExactly(near);
  }

  @Test
  void theResultStaysWhenTheBattleOnlyShowsAfterTheOneBeforeIsGone() {
    playsInARow = true;
    waiting.started(sea, BattleType.NORMAL);
    waiting.lastBattleGone();
    waiting.battleShown();
    now += 60_000;
    waiting.lastBattleGone();

    choose(false, ready(near));

    assertThat(shown).isEmpty();
    now += WaitingBattles.RESULT_SHOWN_MS;
    waiting.goOnWhenDue();
    assertThat(shown).containsExactly(near);
  }

  @Test
  void theMapStaysWhenPlayingInARowIsTurnedOffWhileTheResultShows() {
    playsInARow = true;
    waiting.started(sea, BattleType.NORMAL);
    waiting.lastBattleGone();
    choose(false, ready(near));

    playsInARow = false;
    showResult();

    assertThat(shown).isEmpty();
    assertThat(waiting.isGoingOnByItself()).isFalse();
  }

  @Test
  void enterFirstShowsTheNextBattleAndOnlyThenStartsIt() {
    choose(true, ready(near), ready(far));

    assertThat(press(KeyEvent.VK_ENTER)).isTrue();
    assertThat(shown).containsExactly(near);
    assertThat(fought).isEmpty();

    now += 1000;
    press(KeyEvent.VK_ENTER);
    assertThat(fought).containsExactly(near);
  }

  @Test
  void aKeyHeldDownOrPressedTooSoonStartsNothing() {
    choose(false, ready(near));
    press(KeyEvent.VK_ENTER);
    assertThat(fought).isEmpty();

    now += 1000;
    waiting.keyPressed(key(KeyEvent.VK_SPACE, 0));
    fought.clear();
    waiting.keyPressed(key(KeyEvent.VK_SPACE, 0));
    assertThat(fought).isEmpty();
  }

  @Test
  void afterTheLastBattleOnlyEnterIsDoneAndNotTooSoon() {
    final List<String> done = new ArrayList<>();
    waiting.waitForDone(() -> done.add("done"));
    assertThat(press(KeyEvent.VK_ENTER)).as("meant for the last battle").isTrue();
    waiting.keyReleased(key(KeyEvent.VK_ENTER, 0));
    now += 1000;
    assertThat(press(KeyEvent.VK_SPACE)).isTrue();
    assertThat(done).isEmpty();

    press(KeyEvent.VK_ENTER);
    assertThat(done).containsExactly("done");

    waiting.clear();
    assertThat(press(KeyEvent.VK_SPACE)).isFalse();
  }

  @Test
  void theEnterThatClosesTheLastBattleIsNotDone() {
    final List<String> done = new ArrayList<>();
    waiting.battleShown();
    waiting.waitForDone(() -> done.add("done"));
    now += 60_000;
    waiting.lastBattleGone();

    press(KeyEvent.VK_ENTER);
    waiting.keyReleased(key(KeyEvent.VK_ENTER, 0));
    assertThat(done).isEmpty();

    now += 1000;
    press(KeyEvent.VK_ENTER);
    assertThat(done).containsExactly("done");
  }

  @Test
  void tabGoesThroughTheBattlesThatAreReady() {
    choose(false, ready(near), battle(landing, BattleType.NORMAL, sea), ready(sea));

    press(KeyEvent.VK_TAB);
    press(KeyEvent.VK_TAB);
    waiting.keyPressed(key(KeyEvent.VK_TAB, InputEvent.SHIFT_DOWN_MASK));

    assertThat(shown).containsExactly(near, sea, near);
  }

  @Test
  void ctrlEnterIsLeftToTheMap() {
    choose(false, ready(near));
    now += 1000;

    assertThat(waiting.keyPressed(key(KeyEvent.VK_ENTER, InputEvent.CTRL_DOWN_MASK))).isFalse();
    assertThat(fought).isEmpty();
  }

  @Test
  void nothingMovesByItselfUnlessThePlayerWantsThat() {
    waiting.started(sea, BattleType.NORMAL);
    choose(false, ready(near), ready(far));
    now += 5000;
    waiting.lastBattleGone();

    assertThat(shown).isEmpty();
    assertThat(look(near).next()).isFalse();
    assertThat(fought).isEmpty();
  }

  @Test
  void aCardCanBeClickedBeforeItHasPoppedUp() {
    choose(false, ready(near), ready(far));

    assertThat(waiting.isPoppingUp()).isTrue();
    assertThat(look(far).scale()).isLessThan(1);
    waiting.clicked(far);

    assertThat(fought).containsExactly(far);
  }

  @Test
  void cardsPopUpOnlyOnce() {
    choose(false, ready(near), ready(far));
    now += 1000;
    assertThat(waiting.isPoppingUp()).isFalse();
    waiting.started(near, BattleType.NORMAL);

    choose(false, ready(far));

    assertThat(waiting.isPoppingUp()).isFalse();
    assertThat(look(far).scale()).isEqualTo(1);
  }

  @Test
  void theCardGrowsABitTooFarAndBack() {
    assertThat(WaitingBattles.sizeAt(-10)).isZero();
    assertThat(WaitingBattles.sizeAt(0)).isZero();
    assertThat(WaitingBattles.sizeAt(WaitingBattles.POP_UP_MS * 3 / 5)).isBetween(1.01, 1.2);
    assertThat(WaitingBattles.sizeAt(WaitingBattles.POP_UP_MS)).isEqualTo(1);
  }

  @Test
  void theUnitsOfAWaitingBattleCanChange() {
    choose(false, ready(near), ready(far));
    press(KeyEvent.VK_ENTER);
    final Unit unit = mock(Unit.class);

    waiting.update(
        List.of(
            new WaitingBattle(near, BattleType.NORMAL, null, List.of(unit), List.of()),
            ready(sea)));

    assertThat(waiting.getTerritories()).containsExactly(near, far);
    assertThat(waiting.getBattles())
        .filteredOn(battle -> battle.territory().equals(near))
        .singleElement()
        .satisfies(battle -> assertThat(battle.attackers()).containsExactly(unit));
    assertThat(look(near).next()).isTrue();
  }

  private WaitingBattles.Look look(final Territory territory) {
    return waiting.getBattles().stream()
        .filter(battle -> battle.territory().equals(territory))
        .map(waiting::getLook)
        .findFirst()
        .orElseThrow();
  }

  private void choose(final boolean lastBattleShown, final WaitingBattle... battles) {
    waiting.choose(List.of(battles), lastBattleShown, battle -> fought.add(battle.territory()));
  }

  private boolean press(final int keyCode) {
    final boolean used = waiting.keyPressed(key(keyCode, 0));
    waiting.keyReleased(key(keyCode, 0));
    return used;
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

  private static WaitingBattle battle(
      final Territory territory, final BattleType type, final @Nullable Territory foughtFirst) {
    return new WaitingBattle(territory, type, foughtFirst, List.of(), List.of());
  }

  private static WaitingBattle ready(final Territory territory) {
    return battle(territory, BattleType.NORMAL, null);
  }

  private static Territory territory(final String name) {
    final Territory territory = mock(Territory.class);
    when(territory.getName()).thenReturn(name);
    return territory;
  }
}
