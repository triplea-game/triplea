package games.strategy.triplea.planner;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A planned move with an estimate of where its units end each turn.
 *
 * @param stops Ends before the end of the route if the units can't get there.
 * @param transports Must be at the end of the route before the units go there, to take them aboard.
 */
public record PlannedTrip(PlannedMove move, List<Stop> stops, Set<UUID> transports) {
  /**
   * The end of a turn on the way.
   *
   * @param step The index in the route of the territory.
   * @param turn 1 for the turn that is being played or, between turns, the next one.
   */
  public record Stop(int step, int turn) {}

  /** The part of the move to make this turn, if there is one. */
  public Optional<Leg> legThisTurn() {
    return stops.stream()
        .filter(stop -> stop.turn() == 1)
        .findFirst()
        .map(stop -> new Leg(move.units(), move.route().subList(0, stop.step() + 1)));
  }
}
