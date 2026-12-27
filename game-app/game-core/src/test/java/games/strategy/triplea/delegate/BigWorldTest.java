package games.strategy.triplea.delegate;

import static games.strategy.triplea.delegate.GameDataTestUtil.assertError;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.moveDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.data.properties.BooleanProperty;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.Constants;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Collection;
import java.util.Optional;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class BigWorldTest {
  private final GameData gameData = TestMapGameData.BIG_WORLD_1942.getGameData();

  @Test
  void testCanalMovementNotStartingInCanalZone() {
    final Territory sz28 = territory("SZ 28 Eastern Mediterranean", gameData);
    final Territory sz27 = territory("SZ 27 Aegean Sea", gameData);
    final Territory sz29 = territory("SZ 29 Black Sea", gameData);
    final IDelegateBridge bridge = newDelegateBridge(british(gameData));
    advanceToStep(bridge, "CombatMove");
    final MoveDelegate moveDelegate = moveDelegate(gameData);
    moveDelegate.setDelegateBridgeAndPlayer(bridge);
    moveDelegate.start();
    final Optional<String> error = moveDelegate.move(sz28.getUnits(), new Route(sz28, sz27, sz29));
    assertError(error);
  }

  @Test
  void landAttackOnDefendedNeutralNeedsPusForItsCharge() {
    startGermanCombatMoveWithNeutralCharge(3, 2);

    assertThat(attack("France", "Spain", Matches.unitIsLand()))
        .contains(I18n.text("rules.MoveValidator.tooPoorToViolateNeutrality"));
  }

  @Test
  void landAttackOnDefendedNeutralIsAllowedWithPusForItsCharge() {
    startGermanCombatMoveWithNeutralCharge(3, 3);

    assertThat(attack("France", "Spain", Matches.unitIsLand())).isEmpty();
  }

  @Test
  void landAttacksOnTwoDefendedNeutralsNeedPusForBoth() {
    startGermanCombatMoveWithNeutralCharge(3, 5);

    assertThat(attack("France", "Spain", Matches.unitIsLand())).isEmpty();
    assertThat(attack("Balkans", "Western Turkey", Matches.unitIsLand()))
        .contains(I18n.text("rules.MoveValidator.tooPoorToViolateNeutrality"));
  }

  @Test
  void blitzThroughEmptyNeutralNeedsPusForItAndTheNeutralUnderAttack() {
    startGermanCombatMoveWithNeutralCharge(3, 5);
    ((BooleanProperty)
            gameData
                .getProperties()
                .getEditablePropertiesByName()
                .get(Constants.NEUTRALS_ARE_BLITZABLE))
        .setValue(true);
    final Territory westernTurkey = territory("Western Turkey", gameData);
    gameData.performChange(ChangeFactory.removeUnits(westernTurkey, westernTurkey.getUnits()));
    final Territory balkans = territory("Balkans", gameData);
    final Collection<Unit> armour =
        balkans.getMatches(Matches.unitCanBlitz().and(Matches.unitIsOwnedBy(germans(gameData))));
    assertThat(armour).isNotEmpty();
    final Route blitz = new Route(balkans, westernTurkey, territory("Syria", gameData));

    assertThat(attack("France", "Spain", Matches.unitIsLand())).isEmpty();
    assertThat(moveDelegate(gameData).move(armour, blitz))
        .contains(I18n.text("rules.MoveValidator.tooPoorToViolateNeutrality"));
  }

  @Test
  void reinforcingAnAttackOnDefendedNeutralIsNotChargedAgain() {
    startGermanCombatMoveWithNeutralCharge(3, 3);

    assertThat(attack("France", "Spain", Matches.unitIsLand())).isEmpty();
    assertThat(attack("Vichy France", "Spain", Matches.unitIsLand())).isEmpty();
  }

  @Test
  void airAttackOnDefendedNeutralNeedsNoPus() {
    startGermanCombatMoveWithNeutralCharge(3, 0);

    assertThat(attack("Macedonia", "Western Turkey", Matches.unitIsAir())).isEmpty();
  }

  @Test
  void neutralCannotBeAttackedWhenNeutralsAreImpassable() {
    startGermanCombatMoveWithNeutralCharge(0, 0);
    gameData.getProperties().set(Constants.NEUTRALS_ARE_IMPASSABLE, true);

    assertThat(attack("France", "Spain", Matches.unitIsLand()))
        .contains("Cannot violate neutrality");
  }

  @Test
  void landUnitsCannotBlitzThroughNeutralWhenNeutralsAreImpassable() {
    startGermanCombatMoveWithNeutralCharge(0, 0);
    gameData.getProperties().set(Constants.NEUTRALS_ARE_IMPASSABLE, true);
    ((BooleanProperty)
            gameData
                .getProperties()
                .getEditablePropertiesByName()
                .get(Constants.NEUTRALS_ARE_BLITZABLE))
        .setValue(true);
    final Territory westernTurkey = territory("Western Turkey", gameData);
    gameData.performChange(ChangeFactory.removeUnits(westernTurkey, westernTurkey.getUnits()));
    final Territory balkans = territory("Balkans", gameData);
    final Collection<Unit> armour =
        balkans.getMatches(Matches.unitCanBlitz().and(Matches.unitIsOwnedBy(germans(gameData))));
    assertThat(armour).isNotEmpty();
    final Route blitz = new Route(balkans, westernTurkey, territory("Syria", gameData));

    assertThat(moveDelegate(gameData).move(armour, blitz))
        .contains("Must stop land units when passing through neutral territories");
  }

  private void startGermanCombatMoveWithNeutralCharge(final int charge, final int germanPus) {
    gameData.getProperties().set(Constants.NEUTRAL_CHARGE_PROPERTY, charge);
    final Resource pus = gameData.getResourceList().getResourceOrThrow(Constants.PUS);
    germans(gameData).getResources().putResource(pus, germanPus);
    final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    advanceToStep(bridge, "CombatMove");
    moveDelegate(gameData).setDelegateBridgeAndPlayer(bridge);
    moveDelegate(gameData).start();
  }

  private Optional<String> attack(
      final String from, final String to, final Predicate<Unit> unitsToMove) {
    final Territory start = territory(from, gameData);
    final Collection<Unit> units =
        start.getMatches(
            unitsToMove
                .and(Matches.unitIsNotInfrastructure())
                .and(Matches.unitIsOwnedBy(germans(gameData))));
    return moveDelegate(gameData).move(units, new Route(start, territory(to, gameData)));
  }
}
