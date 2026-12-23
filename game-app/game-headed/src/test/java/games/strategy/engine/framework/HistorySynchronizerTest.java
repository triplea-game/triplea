package games.strategy.engine.framework;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.TechnologyFrontier;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.history.DelegateHistoryWriter;
import games.strategy.engine.history.IDelegateHistoryWriter;
import games.strategy.engine.history.Renderable;
import games.strategy.net.LocalNoOpMessenger;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.GenericTechAdvance;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.triplea.java.Interruptibles;

/** The test thread plays the part of the game thread. */
class HistorySynchronizerTest extends AbstractClientSettingTestCase {
  private final List<Throwable> swingFailures = new CopyOnWriteArrayList<>();

  private final GameData liveData = TestMapGameData.WW2V3_1941.getGameData();
  private final GamePlayer germans = liveData.getPlayerList().getPlayerId("Germans");
  private final List<Unit> infantry =
      liveData.getUnitTypeList().getUnitTypeOrThrow("infantry").create(2, germans);
  private final Unit transport =
      liveData.getUnitTypeList().getUnitTypeOrThrow("transport").create(germans);

  private ServerGame game;
  private IDelegateHistoryWriter historyWriter;
  private GameData historyData;
  private HistorySynchronizer historySynchronizer;

  @BeforeEach
  void showHistoryOfRunningGame() throws Exception {
    germans.getUnitCollection().addAll(infantry);
    germans.getUnitCollection().add(transport);
    game =
        new ServerGame(
            liveData,
            Set.of(),
            Map.of(),
            new Messengers(new LocalNoOpMessenger()),
            mock(LaunchAction.class));
    historyWriter = new DelegateHistoryWriter(game.getMessengers(), liveData);
    historyData = GameDataUtils.cloneGameDataKeepSameHistory(liveData, true);
    historySynchronizer = new HistorySynchronizer(historyData, game);
    SwingUtilities.invokeAndWait(
        () ->
            Thread.currentThread()
                .setUncaughtExceptionHandler((thread, e) -> swingFailures.add(e)));
    broadcaster().stepChanged("germansPlace", "place", germans, 1, "Place", false);
  }

  @AfterEach
  void closeHistory() throws Exception {
    historySynchronizer.deactivate();
    SwingUtilities.invokeAndWait(() -> Thread.currentThread().setUncaughtExceptionHandler(null));
  }

  @Test
  void eventKeepsTheUnitsItWasStartedWith() throws Exception {
    whileSwingIsBusy(
        () -> {
          historyWriter.startEvent("not placed", germans.getUnits());
          game.addChange(ChangeFactory.removeUnits(germans, germans.getUnits()));
        });

    assertThat(lastRenderingData()).isEqualTo(List.of(infantry.get(0), infantry.get(1), transport));
  }

  @Test
  void eventChildKeepsTheUnitsItWasAddedWith() throws Exception {
    final List<Unit> casualties = new ArrayList<>(infantry);
    whileSwingIsBusy(
        () -> {
          historyWriter.startEvent("battle");
          historyWriter.addChildToEvent("casualties", casualties);
          casualties.clear();
        });

    assertThat(lastRenderingData()).isEqualTo(infantry);
  }

  @Test
  void changeKeepsTheValueItWasMadeWith() throws Exception {
    final List<Unit> unloaded = new ArrayList<>(infantry);
    whileSwingIsBusy(
        () -> {
          game.addChange(
              ChangeFactory.unitPropertyChange(transport, unloaded, Unit.PropertyName.UNLOADED));
          unloaded.clear();
        });

    assertThat(historyData.getUnits().get(transport.getId()).getUnloaded()).isEqualTo(infantry);
  }

  @Test
  void techFrontierCanChangeAgainBeforeSwingHandlesTheFirstChange() throws Exception {
    final TechnologyFrontier frontier =
        germans.getTechnologyFrontierList().getFrontiers().getFirst();
    final var tech = new TechThatChangesFrontierWhileSwingWritesIt(liveData, frontier);
    final Change gainTech = ChangeFactory.addAvailableTech(frontier, tech, germans);

    whileSwingIsBusy(() -> game.addChange(gainTech));

    assertThat(swingFailures).isEmpty();
    assertThat(
            historyData
                .getPlayerList()
                .getPlayerId("Germans")
                .getTechnologyFrontierList()
                .getFrontiers()
                .getFirst()
                .getAdvanceByName(tech.getName()))
        .isNotNull();
  }

  private IGameModifiedChannel broadcaster() {
    return (IGameModifiedChannel)
        game.getMessengers().getChannelBroadcaster(IGame.GAME_MODIFICATION_CHANNEL);
  }

  private static void whileSwingIsBusy(final Runnable gameThreadAction) throws Exception {
    final CountDownLatch swingMayContinue = new CountDownLatch(1);
    SwingUtilities.invokeLater(() -> Interruptibles.await(swingMayContinue));
    try {
      gameThreadAction.run();
    } finally {
      swingMayContinue.countDown();
    }
    // returns once everything queued before it has run
    SwingUtilities.invokeAndWait(() -> {});
  }

  private Object lastRenderingData() throws Exception {
    final AtomicReference<Object> renderingData = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () ->
            renderingData.set(
                ((Renderable) historyData.getHistory().getLastNode()).getRenderingData()));
    return renderingData.get();
  }

  /**
   * Makes the race between the two threads happen every time: if the Swing thread writes the live
   * frontier, the game thread's next trigger changes the frontier halfway through.
   */
  private static class TechThatChangesFrontierWhileSwingWritesIt extends GenericTechAdvance {
    private static final long serialVersionUID = 1L;

    private final transient TechnologyFrontier frontier;

    TechThatChangesFrontierWhileSwingWritesIt(
        final GameData data, final TechnologyFrontier frontier) {
      super("first tech", null, data);
      this.frontier = frontier;
    }

    private void writeObject(final ObjectOutputStream out) throws IOException {
      out.defaultWriteObject();
      if (SwingUtilities.isEventDispatchThread()) {
        frontier.addAdvance(new GenericTechAdvance("second tech", null, getData()));
      }
    }
  }
}
