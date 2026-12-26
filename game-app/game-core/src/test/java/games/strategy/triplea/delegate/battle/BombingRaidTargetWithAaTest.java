package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.unitType;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static games.strategy.triplea.delegate.MockDelegateBridge.whenGetRandom;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.delegate.AbstractMoveDelegate;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * A bomber and a tactical bomber raid the airfield or harbour of the United Kingdom, which both
 * have AA of their own. All AA shots hit.
 */
class BombingRaidTargetWithAaTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
  private final Territory unitedKingdom = territory("United Kingdom", gameData);
  private final Unit bomber = addUnit("bomber", germans(gameData));
  private final Unit tacticalBomber = addUnit("tactical_bomber", germans(gameData));

  private Unit addUnit(final String type, final GamePlayer owner) {
    final List<Unit> units = unitType(type, gameData).create(1, owner);
    addTo(unitedKingdom, units);
    return units.get(0);
  }

  private void setProperty(final String unitType, final String name, final String value)
      throws Exception {
    unitType(unitType, gameData).getUnitAttachment().getPropertyOrThrow(name).setValue(value);
  }

  private void raid(final String targetType) {
    final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    advanceToStep(bridge, "germansBattle");
    whenGetRandom(bridge).thenAnswer(everyDieHits -> new int[everyDieHits.<Integer>getArgument(1)]);
    final Unit target =
        unitedKingdom.getMatches(unit -> unit.getType().getName().equals(targetType)).get(0);
    final BattleTracker tracker = AbstractMoveDelegate.getBattleTracker(gameData);
    tracker.addBattle(
        new Route(territory("Germany", gameData), unitedKingdom),
        List.of(bomber, tacticalBomber),
        true,
        germans(gameData),
        bridge,
        null,
        List.of(),
        Map.of(target, Set.of(bomber, tacticalBomber)),
        true);
    tracker.getPendingBattle(unitedKingdom, BattleType.BOMBING_RAID).fight(bridge);
  }

  @Test
  void aaOfTheTargetOnlyHitsUnitsItCanTarget() throws Exception {
    setProperty("airfield", "targetsAA", "bomber");

    raid("airfield");

    assertThat(unitedKingdom.getUnits()).contains(tacticalBomber).doesNotContain(bomber);
  }

  @Test
  void whatTheAaOfTheTargetHitsDoesNotDependOnOtherUnitsWithTheSameTypeOfAa() throws Exception {
    setProperty("airfield", "targetsAA", "tactical_bomber");
    setProperty("harbour", "targetsAA", "bomber");

    raid("harbour");

    assertThat(unitedKingdom.getUnits()).contains(tacticalBomber).doesNotContain(bomber);
  }

  @Test
  void otherKindOfAaHitsTheUnitsThatTheAaOfTheTargetCannot() throws Exception {
    setProperty("airfield", "targetsAA", "bomber");
    setProperty("aaGun", "isAAforBombingThisUnitOnly", "true");
    setProperty("aaGun", "typeAA", "flak");
    setProperty("aaGun", "targetsAA", "tactical_bomber");
    addUnit("aaGun", british(gameData));

    raid("airfield");

    assertThat(unitedKingdom.getUnits()).doesNotContain(bomber, tacticalBomber);
  }
}
