package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.serializer.GameDataOracle;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.display.IDisplay;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.history.DelegateHistoryWriter;
import games.strategy.engine.player.Player;
import games.strategy.triplea.delegate.remote.IAbstractMoveDelegate;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.IntStream;
import javax.annotation.Nullable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.triplea.io.IoUtils;
import org.triplea.sound.ISound;

/**
 * Undoes the moves of an AI player in two games side by side: one as it was saved, the other after
 * another save as text. After every undo, the games and their delegates must be equal field by
 * field, and a move that can't be undone must have the same reason.
 */
class UndoAfterTextSaveTest {

  @ParameterizedTest
  @CsvSource({
    "2026-12_ww2v2_during_combat_move.tsvg, LATEST_FIRST",
    "2026-12_ww2v2_during_combat_move.tsvg, EARLIEST_FIRST",
    "2026-12_ww2v2_during_combat_move.tsvg, SHUFFLED",
    "2026-12_ww2v2_during_place.tsvg, LATEST_FIRST",
    "2026-12_ww2v2_during_place.tsvg, EARLIEST_FIRST",
    "2026-12_ww2v2_during_place.tsvg, SHUFFLED",
  })
  void undoHasTheSameEffectAsWithoutSaving(final String saveName, final Order order)
      throws Exception {
    final GameData original = GameDataManager.loadGame(findSave(saveName)).orElseThrow();
    final GameData reloaded = copyThroughText(original);
    assertSameState(reloaded, original, "after loading");
    final IAbstractMoveDelegate<?> originalDelegate = startCurrentDelegate(original);
    final IAbstractMoveDelegate<?> reloadedDelegate = startCurrentDelegate(reloaded);
    assertThat(originalDelegate.getMovesMade()).isNotEmpty();

    final Random random = new Random(0);
    boolean isAnyUndone;
    do {
      isAnyUndone = false;
      for (final int index : order.arrange(originalDelegate.getMovesMade().size(), random)) {
        final String move = originalDelegate.getMovesMade().get(index).toString();
        final @Nullable String reason = originalDelegate.undoMove(index);
        assertThat(withoutMoveNumber(reloadedDelegate.undoMove(index)))
            .as("reason why this can't be undone: " + move)
            .isEqualTo(withoutMoveNumber(reason));
        if (reason == null) {
          assertSameState(reloaded, original, "after undoing: " + move);
          isAnyUndone = true;
          break;
        }
      }
    } while (isAnyUndone);
  }

  /** The order in which to try to undo the moves that are left. */
  private enum Order {
    LATEST_FIRST,
    EARLIEST_FIRST,
    SHUFFLED;

    List<Integer> arrange(final int count, final Random random) {
      final List<Integer> indexes = new ArrayList<>(IntStream.range(0, count).boxed().toList());
      switch (this) {
        case LATEST_FIRST -> Collections.reverse(indexes);
        case SHUFFLED -> Collections.shuffle(indexes, random);
        case EARLIEST_FIRST -> {}
      }
      return indexes;
    }
  }

  private static Path findSave(final String name) throws IOException {
    return TestDataFileLister.listFilesInTestClasspathDir("save-games").stream()
        .filter(save -> save.getFileName().toString().equals(name))
        .findAny()
        .orElseThrow();
  }

  private static GameData copyThroughText(final GameData data) throws IOException {
    final byte[] save = IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, data));
    final GameData copy = IoUtils.readFromMemory(save, GameDataManager::loadGame).orElseThrow();
    GameDataOracle.readDelegatesFromText(copy);
    return copy;
  }

  /** Goes on with the step in which the game was saved, as the server does after loading. */
  private static IAbstractMoveDelegate<?> startCurrentDelegate(final GameData data) {
    final IDelegate delegate = data.getSequence().getStep().getDelegate();
    delegate.setDelegateBridgeAndPlayer(newBridge(data));
    delegate.start();
    return (IAbstractMoveDelegate<?>) delegate;
  }

  private static IDelegateBridge newBridge(final GameData data) {
    final Player player = mock(Player.class);
    when(player.whatShouldBomberBomb(any(), any(), any()))
        .thenAnswer(invocation -> invocation.<Collection<Unit>>getArgument(1).iterator().next());
    final IDelegateBridge bridge = mock(IDelegateBridge.class);
    when(bridge.getData()).thenReturn(data);
    when(bridge.getGamePlayer()).thenReturn(data.getSequence().getStep().getPlayerId());
    when(bridge.getRemotePlayer()).thenReturn(player);
    when(bridge.getRemotePlayer(any())).thenReturn(player);
    when(bridge.getHistoryWriter()).thenReturn(DelegateHistoryWriter.createNoOpImplementation());
    when(bridge.getDisplayChannelBroadcaster()).thenReturn(mock(IDisplay.class));
    when(bridge.getSoundChannelBroadcaster()).thenReturn(mock(ISound.class));
    doAnswer(
            invocation -> {
              data.performChange(invocation.getArgument(0));
              return null;
            })
        .when(bridge)
        .addChange(any());
    return bridge;
  }

  /** If a move has several dependents, any of them can be named as the reason. */
  private static @Nullable String withoutMoveNumber(final @Nullable String reason) {
    return reason == null ? null : reason.replaceAll("^(Move|Placement) \\d+", "$1");
  }

  private static void assertSameState(
      final GameData actual, final GameData expected, final String when) {
    assertThat(
            ObjectGraphDiff.between(
                withDelegateStates(expected),
                withDelegateStates(actual),
                // the mocked bridge writes no history
                "GameData.gameHistory"))
        .as(when)
        .isEmpty();
  }

  /** The delegates are a transient field of the game. */
  private static Map<String, Object> withDelegateStates(final GameData data) {
    final Map<String, Object> objects = new HashMap<>();
    objects.put("game", data);
    data.getDelegates().forEach(d -> objects.put("delegate " + d.getName(), d.saveState()));
    return objects;
  }
}
