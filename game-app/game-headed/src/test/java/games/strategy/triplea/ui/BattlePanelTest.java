package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.delegate.battle.IBattle;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.data.BattleListing;
import games.strategy.triplea.odds.calculator.PendingBattleSetup;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.panels.map.MapPanel;
import games.strategy.triplea.ui.panels.map.OpeningOdds;
import games.strategy.triplea.ui.panels.map.WaitingBattle;
import java.awt.Dimension;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import javax.annotation.Nullable;
import org.junit.jupiter.api.Test;

final class BattlePanelTest extends AbstractClientSettingTestCase {
  private final GamePlayer germans = mock(GamePlayer.class);
  private final GamePlayer british = mock(GamePlayer.class);
  private final OpeningOdds odds = new OpeningOdds(result -> {});

  @Test
  void aBattleOfAnAiAgainstAPlayerHereWaitsWithItsOdds() {
    final WaitingBattle battle = battleOfOthers(british).orElseThrow();

    assertThat(battle.startedElsewhere()).isTrue();
    assertThat(battle.attackers()).hasSize(1);
    assertThat(battle.defenders()).hasSize(1);
    assertThat(battle.odds()).isEqualTo(odds);
    assertThat(battle.goodFor()).isEqualTo(Side.DEFENSE);
  }

  @Test
  void aBattleBetweenAisWaitsOnlyForWhoWatchesThem() {
    assertThat(battleOfOthers(null))
        .hasValueSatisfying(battle -> assertThat(battle.odds()).isNull());

    ClientSetting.showBattlesWhenObserving.setValue(false);

    assertThat(battleOfOthers(null)).isEmpty();
    assertThat(battleOfOthers(british)).isPresent();
  }

  private Optional<WaitingBattle> battleOfOthers(final @Nullable GamePlayer playsHere) {
    return BattlePanel.battleOfOthers(
        new PendingBattleSetup(
            mock(Territory.class),
            germans,
            british,
            List.of(unitOf(germans)),
            List.of(unitOf(british)),
            List.of(),
            List.of(),
            false),
        player -> player == playsHere,
        setup -> Optional.of(odds));
  }

  private static Unit unitOf(final GamePlayer owner) {
    final Unit unit = mock(Unit.class);
    when(unit.getOwner()).thenReturn(owner);
    return unit;
  }

  @Test
  void shouldAllowBattleWindowToShrinkBelowContentFitSize() {
    final Dimension contentFitSize = new Dimension(1508, 900);

    assertNotEquals(BattlePanel.MINIMUM_BATTLE_WINDOW_DEFAULT_WIDTH, contentFitSize.width);
    assertNotEquals(BattlePanel.MINIMUM_BATTLE_WINDOW_DEFAULT_HEIGHT, contentFitSize.height);

    final Dimension minimumSize = BattlePanel.getMinimumBattleWindowSize(contentFitSize);

    assertEquals(
        new Dimension(
            BattlePanel.MINIMUM_BATTLE_WINDOW_DEFAULT_WIDTH,
            BattlePanel.MINIMUM_BATTLE_WINDOW_DEFAULT_HEIGHT),
        minimumSize);
  }

  @Test
  void keepMinimumWindowDimensionWhenSmallerThanDefault() {
    final Dimension contentFitSize = new Dimension(760, 570);

    final Dimension minimumSize = BattlePanel.getMinimumBattleWindowSize(contentFitSize);

    assertEquals(contentFitSize, minimumSize);
  }

  @Test
  void firstBattleGrowsWindowToFitContent() {
    final Dimension contentFitSize = new Dimension(1508, 900);

    assertThat(BattlePanel.getBattleWindowSize(new Dimension(0, 0), contentFitSize, null))
        .isEqualTo(contentFitSize);
  }

  @Test
  void nextBattleKeepsSizeOfShrunkenWindow() {
    final Dimension contentFitSize = new Dimension(1508, 900);
    final Dimension shrunkenSize = new Dimension(1000, 700);

    assertThat(
            BattlePanel.getBattleWindowSize(
                shrunkenSize, contentFitSize, new Dimension(contentFitSize)))
        .isEqualTo(shrunkenSize);
  }

  @Test
  void largerIconsGrowOnlyTheDimensionThatIsTooSmall() {
    final Dimension userSize = new Dimension(1000, 1200);
    final Dimension previousContentFitSize = new Dimension(1508, 900);
    final Dimension contentFitSize = new Dimension(1800, 1000);

    assertThat(BattlePanel.getBattleWindowSize(userSize, contentFitSize, previousContentFitSize))
        .isEqualTo(new Dimension(1800, 1200));
  }

  @Test
  void aBattleWaitsForTheOneThatHasToBeFoughtFirst() {
    final IBattle seaBattle = battle(territory("Sea"), BattleType.NORMAL);
    final IBattle landing = battle(territory("Land"), BattleType.NORMAL);

    assertThat(
            waitingBattles(
                Set.of(seaBattle, landing), b -> b == landing ? List.of(seaBattle) : List.of()))
        .containsExactly(
            new WaitingBattle(
                landing.getTerritory(),
                BattleType.NORMAL,
                seaBattle.getTerritory(),
                List.of(),
                List.of()),
            new WaitingBattle(
                seaBattle.getTerritory(), BattleType.NORMAL, null, List.of(), List.of()));
  }

  @Test
  void anAirBattleComesBeforeTheBattleInTheSameTerritory() {
    final Territory territory = territory("Land");
    final IBattle airBattle = battle(territory, BattleType.AIR_BATTLE);
    final IBattle groundBattle = battle(territory, BattleType.NORMAL);

    assertThat(
            waitingBattles(
                Set.of(airBattle, groundBattle),
                b -> b == groundBattle ? List.of(airBattle) : List.of()))
        .containsExactly(
            new WaitingBattle(territory, BattleType.AIR_BATTLE, null, List.of(), List.of()));
  }

  private static List<WaitingBattle> waitingBattles(
      final Set<IBattle> battles, final Function<IBattle, Collection<IBattle>> foughtFirst) {
    return BattlePanel.getWaitingBattles(
        new BattleListing(battles, foughtFirst), List.of(), any -> List.of());
  }

  private static IBattle battle(final Territory territory, final BattleType type) {
    final IBattle battle = mock(IBattle.class);
    when(battle.getTerritory()).thenReturn(territory);
    when(battle.getBattleType()).thenReturn(type);
    return battle;
  }

  private static Territory territory(final String name) {
    final Territory territory = mock(Territory.class);
    when(territory.getName()).thenReturn(name);
    return territory;
  }

  @Test
  void theUnitsOnTheMapFollowTheCard() {
    final MapPanel map = mock(MapPanel.class);

    BattlePanel.displayOn(() -> map, lookingBack -> {}).repaintBattleCards();

    verify(map).repaintBattleCards();
  }
}
