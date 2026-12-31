package games.strategy.triplea.ui;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BinaryOperator;
import java.util.function.ObjIntConsumer;
import javax.annotation.Nullable;
import lombok.AllArgsConstructor;
import org.triplea.java.collections.CollectionUtils;
import org.triplea.java.collections.IntegerMap;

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
      final List<Unit> fighters = withoutBystanders(side, units);
      final PowerStrengthAndRolls strengths =
          PowerStrengthAndRolls.build(
              fighters,
              combatValue(
                  side,
                  fighters,
                  withoutBystanders(side.getOpposite(), enemies),
                  supported ? data.getUnitTypeList().getSupportRules() : Set.of()));
      final Map<Unit, Map<UnitType, Integer>> boosts = new HashMap<>();
      final Map<Unit, Map<UnitType, Integer>> boostedBy = new HashMap<>();
      for (final Unit unit : fighters) {
        forEachBoost(
            strengths.getUnitSupportPowerMap().get(unit),
            strengths,
            (boosted, bonus) -> {
              add(boosts, unit, boosted.getType(), bonus, Math::max);
              add(boostedBy, boosted, unit.getType(), bonus, Integer::sum);
            });
        forEachBoost(
            strengths.getUnitSupportRollsMap().get(unit),
            strengths,
            (boosted, bonus) -> add(boosts, unit, boosted.getType(), 0, Math::max));
      }
      final Map<Unit, UnitStrength> strengthOfUnits = new LinkedHashMap<>();
      for (final Unit unit : fighters) {
        final int rolls = Math.max(0, strengths.getRolls(unit));
        strengthOfUnits.put(
            unit,
            new UnitStrength(
                rolls == 0 ? 0 : strengths.getStrength(unit),
                rolls,
                strengths.getPower(unit),
                boosts.getOrDefault(unit, Map.of()),
                boostedBy.getOrDefault(unit, Map.of())));
      }
      return strengthOfUnits;
    }
  }

  private static void forEachBoost(
      final @Nullable IntegerMap<Unit> given,
      final PowerStrengthAndRolls strengths,
      final ObjIntConsumer<Unit> action) {
    if (given == null) {
      return;
    }
    for (final Map.Entry<Unit, Integer> boost : given.entrySet()) {
      if (boost.getValue() > 0 && strengths.getRolls(boost.getKey()) > 0) {
        action.accept(boost.getKey(), boost.getValue());
      }
    }
  }

  private static void add(
      final Map<Unit, Map<UnitType, Integer>> boosts,
      final Unit unit,
      final UnitType type,
      final int bonus,
      final BinaryOperator<Integer> merge) {
    boosts.computeIfAbsent(unit, key -> new HashMap<>()).merge(type, bonus, merge);
  }

  List<Unit> withoutBystanders(final Side side, final Collection<Unit> units) {
    return CollectionUtils.getMatches(
        units,
        unit ->
            // the game keeps forts and the like that fight or change how strong others are
            (!Matches.unitIsInfrastructure().test(unit)
                    || Matches.unitIsSupporterOrHasCombatAbility(side == Side.OFFENSE).test(unit))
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
