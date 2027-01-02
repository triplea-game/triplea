package games.strategy.triplea.planner;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** What the turn estimate needs to know about the units and the map. */
interface MovementPoints {
  boolean isWater(String territory);

  boolean isLandUnit(UUID unit);

  boolean isSeaTransport(UUID unit);

  /** Whether the owner of the troops has a sea transport there now. */
  boolean hasSeaTransport(String seaZone, UUID troops);

  /** What the unit can still use this turn. */
  BigDecimal left(UUID unit);

  BigDecimal perTurn(UUID unit);

  /** Whether the unit has moved this turn, on its own or as cargo. */
  boolean hasMoved(UUID unit);

  /** Whether a map lets units take a step that costs more than they have left. */
  boolean canEnterWithAnyMovementLeft();

  /** The cost of each step, so one less than there are territories in the route. */
  List<BigDecimal> stepCosts(UUID unit, List<String> route);
}
