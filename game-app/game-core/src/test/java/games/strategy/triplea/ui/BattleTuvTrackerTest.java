package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.delegate.battle.BattleState;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

class BattleTuvTrackerTest {
  private final UnitType infantry = mock(UnitType.class);
  private final UnitType tank = mock(UnitType.class);
  private final IntegerMap<UnitType> costs = new IntegerMap<>();

  {
    costs.put(infantry, 3);
    costs.put(tank, 6);
  }

  private final BattleTuvTracker tracker = new BattleTuvTracker(costs, costs);

  private Unit unit(final UnitType type) {
    final Unit unit = mock(Unit.class);
    when(unit.getType()).thenReturn(type);
    return unit;
  }

  @Test
  void beforeAnyLossesTheSwingIsEven() {
    final var summary =
        tracker.summarize(List.of(unit(tank), unit(infantry)), List.of(unit(infantry)));

    assertThat(summary.attackerTotal()).isEqualTo(9);
    assertThat(summary.attackerLost()).isZero();
    assertThat(summary.defenderRemaining()).isEqualTo(3);
    assertThat(summary.attackerSwing()).isZero();
  }

  @Test
  void lossesReduceWhatIsLeftAndMoveTheSwing() {
    final Unit attackingTank = unit(tank);
    final Unit attackingInfantry = unit(infantry);
    final Unit defender1 = unit(infantry);
    final Unit defender2 = unit(tank);

    tracker.addLosses(BattleState.Side.OFFENSE, List.of(attackingInfantry));
    tracker.addLosses(BattleState.Side.DEFENSE, List.of(defender2));
    final var summary = tracker.summarize(List.of(attackingTank), List.of(defender1));

    assertThat(summary.attackerTotal()).isEqualTo(9);
    assertThat(summary.attackerRemaining()).isEqualTo(6);
    assertThat(summary.attackerLost()).isEqualTo(3);
    assertThat(summary.defenderTotal()).isEqualTo(9);
    assertThat(summary.defenderLost()).isEqualTo(6);
    assertThat(summary.attackerSwing()).isEqualTo(3);
  }

  @Test
  void aUnitReportedLostTwiceOrStillListedIsCountedOnce() {
    final Unit attackingTank = unit(tank);

    tracker.addLosses(BattleState.Side.OFFENSE, List.of(attackingTank));
    tracker.addLosses(BattleState.Side.OFFENSE, List.of(attackingTank));
    final var summary = tracker.summarize(List.of(attackingTank), List.of());

    assertThat(summary.attackerTotal()).isEqualTo(6);
    assertThat(summary.attackerLost()).isEqualTo(6);
    assertThat(summary.attackerSwing()).isEqualTo(-6);
  }
}
