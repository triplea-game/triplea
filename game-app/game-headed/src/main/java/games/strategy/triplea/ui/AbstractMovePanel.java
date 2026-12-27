package games.strategy.triplea.ui;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Unit;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.delegate.UndoableMove;
import games.strategy.triplea.delegate.remote.IAbstractMoveDelegate;
import java.awt.Component;
import java.io.Serial;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.triplea.swing.JButtonBuilder;
import org.triplea.swing.SwingComponents;
import org.triplea.swing.key.binding.KeyCode;
import org.triplea.swing.key.binding.SwingKeyBinding;
import org.triplea.util.Tuple;

@Slf4j
public abstract class AbstractMovePanel extends ActionPanel {
  @Serial private static final long serialVersionUID = -4153574987414031433L;

  protected AbstractUndoableMovesPanel undoableMovesPanel;
  private final TripleAFrame frame;
  private boolean listening = false;
  private boolean waitingForHost = false;
  private MoveDescription moveMessage;
  private List<UndoableMove> undoableMoves;
  private volatile CompletableFuture<Void> movesUpdate = CompletableFuture.completedFuture(null);

  @Getter(AccessLevel.PACKAGE)
  private PlayerBridge playerBridge;

  private final JButton cancelMoveButton =
      new JButtonBuilder()
          .title(I18n.text("common.cancel"))
          .actionListener(this::cancelMove)
          .build();
  private final JButton doneButton = createDoneButton();
  private final JButton undoAllButton =
      new JButtonBuilder()
          .title(I18n.text("actions.AbstractMovePanel.undoAll"))
          .actionListener(this::undoAll)
          .build();

  protected AbstractMovePanel(final TripleAFrame frame) {
    super(frame);
    this.frame = frame;
    disableCancelButton();
    undoableMoves = List.of();
  }

  @Override
  public void performDone() {
    if (!waitingForHost && doneMoveAction()) {
      moveMessage = null;
      release();
    }
  }

  protected abstract Component getUnitScrollerPanel();

  /**
   * Subclasses method for done handling
   *
   * @return {@code true} if move action was done successfully
   */
  protected abstract boolean doneMoveAction();

  /** Subclasses method for cancel action handling */
  protected abstract void cancelMoveAction();

  // frame methods

  protected final void clearStatusMessage() {
    frame.clearStatusMessage();
  }

  protected final void setStatusErrorMessage(final String message) {
    frame.setStatusErrorMessage(message);
  }

  protected final void setStatusWarningMessage(final String message) {
    frame.setStatusWarningMessage(message);
  }

  protected final boolean getListening() {
    return listening;
  }

  protected final void setMoveMessage(final MoveDescription message) {
    moveMessage = message;
  }

  protected final List<UndoableMove> getUndoableMoves() {
    return undoableMoves;
  }

  protected final void enableCancelButton() {
    cancelMoveButton.setEnabled(true);
  }

  private void disableCancelButton() {
    cancelMoveButton.setEnabled(false);
  }

  @SuppressWarnings("unchecked")
  private IAbstractMoveDelegate<UndoableMove> getMoveDelegate() {
    return (IAbstractMoveDelegate<UndoableMove>) playerBridge.getRemoteDelegate();
  }

  private void updateMoves() {
    final List<UndoableMove> movesMade = getMoveDelegate().getMovesMade();
    SwingUtilities.invokeLater(() -> showMoves(movesMade));
  }

  private void showMoves(final List<UndoableMove> movesMade) {
    undoableMoves = movesMade;
    this.undoableMovesPanel.setMoves(new ArrayList<>(undoableMoves));
    undoAllButton.setEnabled(!undoableMoves.isEmpty());
    onMovesShown(undoableMoves);
  }

  /** Called with the moves made in this phase, whenever they may have changed. */
  protected void onMovesShown(final List<UndoableMove> movesMade) {}

  /**
   * Makes a call to the host without freezing the UI while waiting for the answer. Until then, this
   * panel ignores clicks on the map, and its buttons. Must be called from the EDT.
   *
   * @param hostCall Run on a background thread.
   * @param onAnswer Run on the EDT with the answer, unless the player's step has ended.
   */
  protected final <T> void callHost(final Supplier<T> hostCall, final Consumer<T> onAnswer) {
    if (waitingForHost) {
      return;
    }
    waitingForHost = true;
    CompletableFuture.supplyAsync(hostCall)
        .whenComplete(
            (answer, throwable) ->
                SwingUtilities.invokeLater(
                    () -> {
                      waitingForHost = false;
                      if (throwable != null) {
                        log.warn("Failed to get an answer from the host", throwable);
                      } else if (listening) {
                        onAnswer.accept(answer);
                      }
                    }));
  }

  @Override
  public final boolean isActive() {
    return super.isActive() && !waitingForHost;
  }

  protected final void cancelMove() {
    cancelMoveAction();
    if (frame != null) {
      frame.clearStatusMessage();
    }
    this.setEnabled(false);
    disableCancelButton();
  }

  /**
   * Undoes the move.
   *
   * @param onAnswer Run on the EDT with whether the move was undone.
   */
  final void undoMove(final int moveIndex, final Consumer<Boolean> onAnswer) {
    undo(
        moveDelegate -> undoInReverseOrder(moveDelegate, List.of(moveIndex)),
        errors -> {
          onAnswer.accept(errors.isEmpty());
          showUndoErrors(errors);
        });
  }

  private void undoAll() {
    final List<Integer> moveIndexes =
        IntStream.range(0, getUndoableMoves().size()).boxed().collect(Collectors.toList());
    undo(moveDelegate -> undoInReverseOrder(moveDelegate, moveIndexes), errors -> {});
  }

  /** Executes an undo move for any of the units passed in as a parameter. */
  void undoMoves(final Set<Unit> units) {
    undo(
        moveDelegate -> {
          final Set<UndoableMove> movesToUndo = getMovesToUndo(units, moveDelegate.getMovesMade());
          return movesToUndo.isEmpty()
              ? List.of(I18n.text("actions.AbstractMovePanel.undoFailed"))
              : undoInReverseOrder(
                  moveDelegate,
                  movesToUndo.stream().map(UndoableMove::getIndex).collect(Collectors.toList()));
        },
        this::showUndoErrors);
  }

  /**
   * Undoes moves, then shows the moves that are left.
   *
   * @param undoAction Undoes the moves and returns any errors. Run on a background thread.
   * @param onErrors Run on the EDT with the errors, which may be empty.
   */
  private void undo(
      final Function<IAbstractMoveDelegate<UndoableMove>, List<String>> undoAction,
      final Consumer<List<String>> onErrors) {
    changeMoves(
        undoAction,
        errors -> {
          undoMoveSpecific();
          onErrors.accept(errors);
        });
  }

  /**
   * Makes or undoes moves, then shows the moves that are made now.
   *
   * @param action Run on a background thread.
   * @param onAnswer Run on the EDT with what the action returned.
   */
  protected final <T> void changeMoves(
      final Function<IAbstractMoveDelegate<UndoableMove>, T> action, final Consumer<T> onAnswer) {
    final IAbstractMoveDelegate<UndoableMove> moveDelegate = getMoveDelegate();
    callHost(
        () -> {
          final T result = action.apply(moveDelegate);
          return Tuple.of(result, moveDelegate.getMovesMade());
        },
        resultAndMovesMade -> {
          // clean up any state we may have
          cancelMove();
          showMoves(resultAndMovesMade.getSecond());
          onAnswer.accept(resultAndMovesMade.getFirst());
        });
  }

  private void showUndoErrors(final List<String> errors) {
    if (!errors.isEmpty()) {
      JOptionPane.showMessageDialog(
          getTopLevelAncestor(),
          String.join("\n", errors),
          I18n.text("actions.AbstractMovePanel.undoFailedTitle"),
          JOptionPane.ERROR_MESSAGE);
    }
  }

  /**
   * Undoes the moves, from the largest index to the smallest. Undo will reorder move index numbers,
   * so going top down avoids this renumbering.
   *
   * @return The errors from the moves that could not be undone.
   */
  @VisibleForTesting
  static List<String> undoInReverseOrder(
      final IAbstractMoveDelegate<?> moveDelegate, final Collection<Integer> moveIndexes) {
    return moveIndexes.stream()
        .sorted(Comparator.reverseOrder())
        .map(moveDelegate::undoMove)
        .filter(Objects::nonNull)
        .collect(Collectors.toList());
  }

  private static Set<UndoableMove> getMovesToUndo(
      final Set<Unit> units, final List<UndoableMove> movesMade) {
    final Set<UndoableMove> movesToUndo = new HashSet<>();

    if (movesMade != null) {
      for (final UndoableMove move : movesMade) {
        if (move != null && units.stream().anyMatch(move::containsUnit) && move.getCanUndo()) {
          movesToUndo.add(move);
        }
      }
    }
    return movesToUndo;
  }

  /** Subclasses method for undo handling. */
  protected abstract void undoMoveSpecific();

  public final MoveDescription waitForMove(final PlayerBridge bridge) {
    setUpOffEdt(bridge);
    waitForRelease();
    cleanUpOffEdt();
    final MoveDescription returnValue = moveMessage;
    moveMessage = null;
    return returnValue;
  }

  protected final void setUpOffEdt(final PlayerBridge bridge) {
    SwingUtilities.invokeLater(
        () -> {
          setUpSpecific();
          this.playerBridge = bridge;
          movesUpdate =
              CompletableFuture.runAsync(this::updateMoves)
                  .exceptionally(
                      e -> {
                        log.warn("Failed to receive move updates", e);
                        return null;
                      });

          if (listening) {
            throw new IllegalStateException("Not listening");
          }
          listening = true;
          if (getRootPane() != null) {
            SwingKeyBinding.addKeyBinding(getRootPane(), KeyCode.ESCAPE, this::cancelMove);
          }
        });
  }

  @Override
  public final void setActive(final boolean active) {
    super.setActive(active);
    SwingUtilities.invokeLater(this::cancelMove);
  }

  protected final void display(final GamePlayer gamePlayer, final String actionLabel) {
    super.display(gamePlayer);
    SwingUtilities.invokeLater(
        () -> {
          removeAll();
          add(movedUnitsPanel(actionLabel));
          refresh.run();
        });
  }

  protected List<Component> getAdditionalButtons() {
    return List.of();
  }

  protected abstract boolean setCancelButton();

  private JPanel movedUnitsPanel(final String actionLabel) {
    final JPanel movedUnitsPanel = new JPanel();
    movedUnitsPanel.setLayout(new BoxLayout(movedUnitsPanel, BoxLayout.Y_AXIS));

    this.actionLabel.setText(actionLabel);
    movedUnitsPanel.add(SwingComponents.leftBox(this.actionLabel));

    final JPanel buttonsPanel = new JPanel();
    if (setCancelButton()) {
      buttonsPanel.add(cancelMoveButton);
    }
    buttonsPanel.add(doneButton);
    buttonsPanel.add(undoAllButton);
    movedUnitsPanel.add(buttonsPanel);

    // Add any additional buttons on their own lines, since their text may be
    // arbitrarily long.
    getAdditionalButtons().forEach(movedUnitsPanel::add);
    movedUnitsPanel.add(undoableMovesPanel);
    movedUnitsPanel.add(Box.createGlue());
    return movedUnitsPanel;
  }

  final void cleanUpOffEdt() {
    // The step can end as soon as this returns, and the host answers only until then
    movesUpdate.join();
    SwingUtilities.invokeLater(
        () -> {
          if (!listening) {
            throw new IllegalStateException("Not listening");
          }
          listening = false;
          cleanUpSpecific();
          playerBridge = null;
          disableCancelButton();
          removeAll();
          refresh.run();
        });
  }

  /** Subclasses method for set-up */
  protected abstract void setUpSpecific();

  /** Subclasses method for cleanup */
  protected abstract void cleanUpSpecific();
}
