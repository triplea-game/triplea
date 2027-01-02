package games.strategy.triplea.planner;

import games.strategy.engine.data.GameMap;
import games.strategy.engine.data.RelationshipTracker;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitsList;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.triplea.Properties;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.TerritoryEffectHelper;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.AllArgsConstructor;

/** Movement points as they are in a game. */
@AllArgsConstructor
class GameMovementPoints implements MovementPoints {
  private final GameMap map;
  private final UnitsList units;
  private final RelationshipTracker relationshipTracker;
  private final GameProperties properties;

  @Override
  public boolean isWater(final String territory) {
    return map.getTerritoryOrThrow(territory).isWater();
  }

  @Override
  public boolean isLandUnit(final UUID unit) {
    return Matches.unitIsLand().test(units.get(unit));
  }

  @Override
  public boolean isSeaTransport(final UUID unit) {
    return Matches.unitIsSeaTransport().test(units.get(unit));
  }

  @Override
  public boolean hasSeaTransport(final String seaZone, final UUID troops) {
    return map.getTerritoryOrThrow(seaZone)
        .anyUnitsMatch(
            Matches.unitIsSeaTransport().and(Matches.unitIsOwnedBy(units.get(troops).getOwner())));
  }

  @Override
  public BigDecimal left(final UUID unit) {
    return units.get(unit).getMovementLeft();
  }

  @Override
  public BigDecimal perTurn(final UUID unit) {
    // without the bonus, eg: from a naval base, which only counts for the current turn
    final Unit mover = units.get(unit);
    return BigDecimal.valueOf(mover.getUnitAttachment().getMovement(mover.getOwner()));
  }

  @Override
  public boolean hasMoved(final UUID unit) {
    return units.get(unit).hasMoved();
  }

  @Override
  public boolean canEnterWithAnyMovementLeft() {
    return Properties.getEnterTerritoriesWithHigherMovementCostsThenRemainingMovement(properties);
  }

  @Override
  public List<BigDecimal> stepCosts(final UUID unitId, final List<String> route) {
    final Unit unit = units.get(unitId);
    final List<BigDecimal> costs =
        route.stream()
            .skip(1)
            .map(name -> TerritoryEffectHelper.getMovementCost(map.getTerritoryOrThrow(name), unit))
            .collect(Collectors.toList());
    if (givesFreeStep(route.getFirst(), unit)) {
      costs.set(0, costs.getFirst().subtract(BigDecimal.ONE));
    }
    if (givesFreeStep(route.getLast(), unit)) {
      costs.set(costs.size() - 1, costs.getLast().subtract(BigDecimal.ONE));
    }
    return costs;
  }

  /** An allied air base gives aircraft that start or end there one step for free. */
  private boolean givesFreeStep(final String territoryName, final Unit unit) {
    final Territory territory = map.getTerritoryOrThrow(territoryName);
    return Matches.unitIsAir().test(unit)
        && TerritoryAttachment.hasAirBase(territory)
        && relationshipTracker.isAllied(territory.getOwner(), unit.getOwner());
  }
}
