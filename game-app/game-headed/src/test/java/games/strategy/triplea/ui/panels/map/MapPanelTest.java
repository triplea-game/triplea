package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.triplea.image.MapImage;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.UiContext;
import games.strategy.triplea.ui.mapdata.MapData;
import games.strategy.ui.ImageScrollModel;
import games.strategy.ui.ImageScrollerSmallView;
import java.awt.Dimension;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.image.BufferedImage;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.RepaintManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.triplea.java.Interruptibles;

final class MapPanelTest extends AbstractClientSettingTestCase {
  private final AtomicBoolean gameEnded = new AtomicBoolean();

  /** Counts the turns of the scroll loop, which asks for the scroll speed in each one. */
  private final AtomicInteger scrollSteps = new AtomicInteger();

  private MapPanel mapPanel;

  @BeforeEach
  void setUp() {
    final MapData mapData = mock(MapData.class);
    when(mapData.getMapDimensions()).thenReturn(new Dimension(1000, 1000));
    final MapImage mapImage = mock(MapImage.class);
    when(mapImage.getSmallMapImage())
        .thenReturn(new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB));
    final UiContext uiContext = mock(UiContext.class);
    when(uiContext.getMapData()).thenReturn(mapData);
    when(uiContext.getMapImage()).thenReturn(mapImage);
    when(uiContext.getScale()).thenReturn(1.0);
    when(uiContext.isShutDown()).thenAnswer(invocation -> gameEnded.get());
    mapPanel =
        new MapPanel(
            new GameData(),
            mock(ImageScrollerSmallView.class),
            uiContext,
            mock(ImageScrollModel.class),
            () -> {
              scrollSteps.incrementAndGet();
              return 1;
            });
    // stops the timer for scrolling at the map's edge, which fails without a display
    for (final MouseListener listener : mapPanel.getMouseListeners()) {
      listener.mouseExited(newMouseEvent(MouseEvent.NOBUTTON));
    }
  }

  @Test
  void finishedBattlesCanBeHiddenAlsoWhenOneIsOpen() {
    final BattleCard card =
        new BattleCard(
            mock(Territory.class),
            "Germans",
            "Russians",
            List.of(),
            List.of(),
            Map.of(),
            false,
            (side, units) -> 0);
    mapPanel.setBattleCards(List.of(card));
    assertThat(mapPanel.hasWaitingOrFinishedBattles()).as("still fought").isFalse();

    card.keep();
    card.end("Germans win", 0);
    card.advance(60_000);
    assertThat(mapPanel.hasWaitingOrFinishedBattles()).isTrue();

    card.openAgain();
    assertThat(mapPanel.hasWaitingOrFinishedBattles()).isTrue();
  }

  @Test
  void hidingTheBoostsRedrawsAnOpenMapOnly() {
    final RepaintManager before = RepaintManager.currentManager(mapPanel);
    final RepaintManager repaints = mock(RepaintManager.class);
    RepaintManager.setCurrentManager(repaints);
    try {
      mapPanel.addNotify();
      clearInvocations(repaints);
      ClientSetting.showBattleBoosts.setValue(false);
      verify(repaints).addDirtyRegion(eq(mapPanel), anyInt(), anyInt(), anyInt(), anyInt());

      mapPanel.removeNotify();
      clearInvocations(repaints);
      ClientSetting.showBattleBoosts.setValue(true);
      verify(repaints, never())
          .addDirtyRegion(eq(mapPanel), anyInt(), anyInt(), anyInt(), anyInt());
    } finally {
      RepaintManager.setCurrentManager(before);
    }
  }

  @AfterEach
  void endGame() {
    gameEnded.set(true);
  }

  @ParameterizedTest
  @ValueSource(ints = {MouseEvent.BUTTON1, MouseEvent.BUTTON2, MouseEvent.BUTTON3})
  void ordinaryClickStartsNoScrollLoop(final int button) {
    press(button);
    release(button);

    await()
        .during(Duration.ofMillis(200))
        .atMost(Duration.ofSeconds(1))
        .until(() -> scrollSteps.get() == 0);
  }

  @ParameterizedTest
  @ValueSource(ints = {4, 5})
  void scrollLoopRunsUntilTheButtonIsReleased(final int button) {
    press(button);
    await().until(() -> scrollSteps.get() > 2);

    release(button);

    awaitEndOfScrollLoop();
  }

  @Test
  void ordinaryClickEndsTheScrollLoopWhenTheReleaseWentMissing() {
    press(5);
    await().until(() -> scrollSteps.get() > 2);

    press(MouseEvent.BUTTON1);

    awaitEndOfScrollLoop();
  }

  @Test
  void buttonWithAMissedReleaseDoesNotScrollAgainAfterAnOrdinaryClick() {
    press(5);
    press(MouseEvent.BUTTON1);

    press(4);
    release(4);

    awaitEndOfScrollLoop();
  }

  @Test
  void gameEndEndsTheScrollLoopWhenTheReleaseWentMissing() {
    press(5);
    await().until(() -> scrollSteps.get() > 2);

    gameEnded.set(true);

    awaitEndOfScrollLoop();
  }

  private void press(final int button) {
    for (final MouseListener listener : mapPanel.getMouseListeners()) {
      listener.mousePressed(newMouseEvent(button));
    }
  }

  private void release(final int button) {
    for (final MouseListener listener : mapPanel.getMouseListeners()) {
      listener.mouseReleased(newMouseEvent(button));
    }
  }

  /** Mocked because a real event refuses buttons 4 and 5 when there is no display. */
  private static MouseEvent newMouseEvent(final int button) {
    final MouseEvent event = mock(MouseEvent.class);
    when(event.getButton()).thenReturn(button);
    return event;
  }

  private void awaitEndOfScrollLoop() {
    await()
        .until(
            () -> {
              final int steps = scrollSteps.get();
              Interruptibles.sleep(200);
              return scrollSteps.get() == steps;
            });
  }

  @Test
  void theShortestWayCanGoAcrossTheEdgeOfTheMap() {
    assertThat(MapPanel.shortestWay(-900, 1000, true)).isEqualTo(100);
    assertThat(MapPanel.shortestWay(-900, 1000, false)).isEqualTo(900);
    assertThat(MapPanel.shortestWay(300, 1000, true)).isEqualTo(300);
  }
}
