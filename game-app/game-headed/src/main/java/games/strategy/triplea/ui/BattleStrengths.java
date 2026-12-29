package games.strategy.triplea.ui;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.Properties;
import games.strategy.triplea.attachments.UnitSupportAttachment;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.TerritoryEffectHelper;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.power.calculator.CombatValue;
import games.strategy.triplea.delegate.power.calculator.CombatValueBuilder;
import games.strategy.triplea.delegate.power.calculator.PowerStrengthAndRolls;
import games.strategy.triplea.ui.panels.map.BattleCard.Strengths;
import games.strategy.triplea.ui.panels.map.BattleCard.UnitStrength;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.AllArgsConstructor;
import org.triplea.java.collections.CollectionUtils;

/** How strong units are in a battle, with support and the effects of its territory. */
@AllArgsConstructor
final class BattleStrengths implements Strengths {
  private final GameData data;
  private final BattleType battleType;
  private final Territory territory;

  @Override
  public Map<Unit, UnitStrength> of(
      final Side side,
      final Collection<Unit> units,
      final Collection<Unit> enemies,
      final boolean supported) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      final List<Unit> fighters = withoutBystanders(units);
      final PowerStrengthAndRolls strengths =
          PowerStrengthAndRolls.build(
              fighters,
              combatValue(
                  side,
                  fighters,
                  withoutBystanders(enemies),
                  supported ? data.getUnitTypeList().getSupportRules() : Set.of()));
      final Map<Unit, UnitStrength> strengthOfUnits = new LinkedHashMap<>();
      for (final Unit unit : fighters) {
        final int rolls = Math.max(0, strengths.getRolls(unit));
        strengthOfUnits.put(
            unit,
            new UnitStrength(
                rolls == 0 ? 0 : strengths.getStrength(unit), rolls, strengths.getPower(unit)));
      }
      return strengthOfUnits;
    }
  }

  List<Unit> withoutBystanders(final Collection<Unit> units) {
    return CollectionUtils.getMatches(
        units,
        unit ->
            !Matches.unitIsInfrastructure().test(unit)
                && !(territory.isWater() && Matches.unitIsLand().test(unit)));
  }

  private CombatValue combatValue(
      final Side side,
      final List<Unit> units,
      final List<Unit> enemies,
      final Collection<UnitSupportAttachment> supportRules) {
    final boolean lhtrHeavyBombers = Properties.getLhtrHeavyBombers(data.getProperties());
    if (battleType.isAirBattle()) {
      return CombatValueBuilder.airBattleCombatValue()
          .side(side)
          .lhtrHeavyBombers(lhtrHeavyBombers)
          .gameDiceSides(data.getDiceSides())
          .build();
    }
    return CombatValueBuilder.mainCombatValue()
        .enemyUnits(enemies)
        .friendlyUnits(units)
        .side(side)
        .gameSequence(data.getSequence())
        .supportAttachments(supportRules)
        .lhtrHeavyBombers(lhtrHeavyBombers)
        .gameDiceSides(data.getDiceSides())
        .territoryEffects(TerritoryEffectHelper.getEffects(territory))
        .build();
  }
}
