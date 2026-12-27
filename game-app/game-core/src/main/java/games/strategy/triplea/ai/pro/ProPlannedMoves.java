package games.strategy.triplea.ai.pro;

import games.strategy.engine.data.GameState;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import lombok.Getter;
import lombok.Setter;

/**
 * The moves a Pro AI has yet to make this turn, for showing them in Debug > Hard AI. Only the AI's
 * thread changes them, and it calls the listeners.
 */
public final class ProPlannedMoves {
  /**
   * @param forecast The AI decides on this move again once its phase starts.
   */
  public record PlannedMove(List<Territory> route, boolean forecast) {}

  @Getter private volatile List<PlannedMove> moves = List.of();
  @Setter private volatile Runnable changeListener = () -> {};

  /** Called when the plan for the whole turn is ready, before the first move. */
  @Setter private volatile Runnable turnPlannedListener = () -> {};

  /**
   * @param routes May belong to a copy of {@code data}.
   * @param combatMoves How many of the routes, from the first on, are the combat moves.
   */
  void planTurn(final List<Route> routes, final int combatMoves, final GameState data) {
    setMoves(
        IntStream.range(0, routes.size())
            .mapToObj(
                i ->
                    new PlannedMove(
                        routes.get(i).getAllTerritories().stream()
                            .map(t -> data.getMap().getTerritoryOrNull(t.getName()))
                            .toList(),
                        i >= combatMoves))
            .toList());
    turnPlannedListener.run();
  }

  /** Adds moves that are about to be made; those the plan already has are not doubled. */
  public void add(final List<MoveDescription> nextMoves) {
    final List<PlannedMove> added = nextMoves.stream().map(ProPlannedMoves::toPlannedMove).toList();
    final List<PlannedMove> newMoves = new ArrayList<>(moves);
    newMoves.removeAll(added);
    newMoves.addAll(added);
    setMoves(newMoves);
  }

  public void remove(final MoveDescription move) {
    final List<PlannedMove> newMoves = new ArrayList<>(moves);
    newMoves.remove(toPlannedMove(move));
    setMoves(newMoves);
  }

  void keepForecast() {
    setMoves(moves.stream().filter(PlannedMove::forecast).toList());
  }

  void clear() {
    setMoves(List.of());
  }

  private void setMoves(final List<PlannedMove> newMoves) {
    moves = List.copyOf(newMoves);
    changeListener.run();
  }

  private static PlannedMove toPlannedMove(final MoveDescription move) {
    return new PlannedMove(move.getRoute().getAllTerritories(), false);
  }
}
