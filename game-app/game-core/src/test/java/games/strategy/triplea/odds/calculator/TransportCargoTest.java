package games.strategy.triplea.odds.calculator;

import static games.strategy.triplea.delegate.GameDataTestUtil.americans;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.random.ScriptedRandomSource;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** Land units aboard a transport are lost with it, whichever calculator runs the battle. */
class TransportCargoTest extends AbstractClientSettingTestCase {
  private static final int TRANSPORT = 8;
  private static final int INFANTRY = 3;
  private static final int ARMOUR = 5;

  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final Territory seaZone = territory("1 Sea Zone", gameData);

  private enum Calculator {
    STANDARD,
    BETA
  }

  private record Options(
      int retreatAfterRound, int retreatAfterXUnitsLeft, String defenderOrderOfLosses) {}

  @ParameterizedTest
  @EnumSource
  void cargoSinksWithItsTransport(final Calculator calculator) {
    final List<Unit> transports = transport(gameData).create(1, germans(gameData));

    assertThat(
            swingWhenFightersSinkOnePerRound(
                calculator, 1, withInfantry(transports, transports.getFirst())))
        .isEqualTo(TRANSPORT + 2 * INFANTRY);
  }

  @ParameterizedTest
  @CsvSource({"STANDARD, 0", "STANDARD, 1", "STANDARD, 2", "BETA, 0", "BETA, 1", "BETA, 2"})
  void emptyTransportsSinkFirst(final Calculator calculator, final int loaded) {
    final List<Unit> transports = transport(gameData).create(3, germans(gameData));

    assertThat(
            swingWhenFightersSinkOnePerRound(
                calculator, 2, withInfantry(transports, transports.get(loaded))))
        .isEqualTo(2 * TRANSPORT);
  }

  @ParameterizedTest
  @CsvSource({"STANDARD, 0", "STANDARD, 1", "STANDARD, 2", "BETA, 0", "BETA, 1", "BETA, 2"})
  void emptyTransportsSinkFirstInAnOrderOfLosses(final Calculator type, final int loaded) {
    transport(gameData).getUnitAttachment().setDefense(0);
    final List<Unit> transports = transport(gameData).create(3, germans(gameData));

    assertThat(
            swing(
                type,
                new Options(2, -1, "*^transport"),
                fighter(gameData).create(1, americans(gameData)),
                withInfantry(transports, transports.get(loaded))))
        .isEqualTo(2 * TRANSPORT);
  }

  @ParameterizedTest
  @EnumSource
  void theAttackersCargoSinksWithItsTransport(final Calculator calculator) {
    final List<Unit> transports = transport(gameData).create(1, americans(gameData));

    assertThat(
            swing(
                calculator,
                new Options(-1, -1, null),
                withInfantry(transports, transports.getFirst()),
                fighter(gameData).create(1, germans(gameData))))
        .isEqualTo(-(TRANSPORT + 2 * INFANTRY));
  }

  @ParameterizedTest
  @EnumSource
  void retreatingCargoIsNeitherCountedNorLost(final Calculator type) {
    transport(gameData).getUnitAttachment().setDefense(0);
    final List<Unit> transports = transport(gameData).create(1, americans(gameData));
    final Collection<Unit> attacking = withInfantry(transports, transports.getFirst());
    attacking.addAll(fighter(gameData).create(1, americans(gameData)));

    assertThat(
            swing(
                type,
                new Options(-1, 2, null),
                attacking,
                transport(gameData).create(4, germans(gameData))))
        .isEqualTo(TRANSPORT);
  }

  @ParameterizedTest
  @EnumSource
  void aHalfFullTransportTakesOnlyItsOwnCargoDown(final Calculator calculator) {
    final List<Unit> transports = transport(gameData).create(2, germans(gameData));
    final Collection<Unit> defending = new ArrayList<>(transports);
    for (final Unit transport : transports) {
      final Unit tank = armour(gameData).create(1, germans(gameData)).getFirst();
      tank.setTransportedBy(transport);
      defending.add(tank);
    }

    assertThat(swingWhenFightersSinkOnePerRound(calculator, 1, defending))
        .isEqualTo(TRANSPORT + ARMOUR);
  }

  private Collection<Unit> withInfantry(final List<Unit> transports, final Unit loaded) {
    final Collection<Unit> units = new ArrayList<>(transports);
    final List<Unit> cargo = infantry(gameData).create(2, loaded.getOwner());
    cargo.forEach(unit -> unit.setTransportedBy(loaded));
    units.addAll(cargo);
    return units;
  }

  private double swingWhenFightersSinkOnePerRound(
      final Calculator type, final int rounds, final Collection<Unit> defending) {
    transport(gameData).getUnitAttachment().setDefense(0);
    return swing(
        type,
        new Options(rounds, -1, null),
        fighter(gameData).create(1, americans(gameData)),
        defending);
  }

  private double swing(
      final Calculator type,
      final Options options,
      final Collection<Unit> attacking,
      final Collection<Unit> defending) {
    return results(type, options, attacking, defending)
        .getAverageTuvSwing(americans(gameData), attacking, germans(gameData), defending, gameData);
  }

  private AggregateResults results(
      final Calculator type,
      final Options options,
      final Collection<Unit> attacking,
      final Collection<Unit> defending) {
    if (type == Calculator.STANDARD) {
      final BattleCalculator calculator = new BattleCalculator(gameData);
      calculator.setRandomSource(ScriptedRandomSource.alwaysHits());
      calculator.setRetreatAfterRound(options.retreatAfterRound());
      calculator.setRetreatAfterXUnitsLeft(options.retreatAfterXUnitsLeft());
      calculator.setDefenderOrderOfLosses(options.defenderOrderOfLosses());
      return calculator.calculate(
          americans(gameData),
          germans(gameData),
          seaZone,
          attacking,
          defending,
          List.of(),
          List.of(),
          false,
          5);
    }
    final BoundedContextBattleCalculator calculator = new BoundedContextBattleCalculator();
    calculator.setGameData(gameData);
    calculator.setRandomSource(ScriptedRandomSource.alwaysHits());
    calculator.setRetreatAfterRound(options.retreatAfterRound());
    calculator.setRetreatAfterXUnitsLeft(options.retreatAfterXUnitsLeft());
    calculator.setDefenderOrderOfLosses(options.defenderOrderOfLosses());
    return calculator.calculate(
        americans(gameData),
        germans(gameData),
        seaZone,
        attacking,
        defending,
        List.of(),
        List.of(),
        false,
        5);
  }
}
