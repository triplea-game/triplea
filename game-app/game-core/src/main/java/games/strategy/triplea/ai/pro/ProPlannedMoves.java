package games.strategy.triplea.ai.pro;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;
import javax.annotation.Nullable;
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

  private volatile @Nullable GameData predictedBoard = null;

  private final List<Runnable> changeListeners = new CopyOnWriteArrayList<>();

  /** Called when the plan for the whole turn is ready, before the first move. */
  @Setter private volatile Runnable turnPlannedListener = () -> {};

  /**
   * @param routes May belong to a copy of {@code data}.
   * @param combatMoves How many of the routes, from the first on, are the combat moves.
   */
  void planTurn(
      final List<Route> routes,
      final int combatMoves,
      final GameData data,
      final GameData predictedBoard) {
    this.predictedBoard = predictedBoard;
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

  /**
   * Returns a copy of {@code data} as the AI expects it at the end of its turn, or null if it made
   * none this round.
   */
  public @Nullable GameData getPredictedBoard(final GameData data) {
    final GameData board = predictedBoard;
    // An AI with nothing to place skips that step, and keeps its board until it buys again
    return board != null && board.getSequence().getRound() == data.getSequence().getRound()
        ? board
        : null;
  }

  void clearPredictedBoard() {
    predictedBoard = null;
  }

  public void addChangeListener(final Runnable listener) {
    changeListeners.add(listener);
  }

  public void removeChangeListener(final Runnable listener) {
    changeListeners.remove(listener);
  }

  private void setMoves(final List<PlannedMove> newMoves) {
    moves = List.copyOf(newMoves);
    changeListeners.forEach(Runnable::run);
  }

  private static PlannedMove toPlannedMove(final MoveDescription move) {
    return new PlannedMove(move.getRoute().getAllTerritories(), false);
  }
}
