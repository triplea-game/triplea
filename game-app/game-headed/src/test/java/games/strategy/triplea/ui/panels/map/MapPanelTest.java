package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.triplea.image.MapImage;
import games.strategy.triplea.ui.UiContext;
import games.strategy.triplea.ui.mapdata.MapData;
import games.strategy.ui.ImageScrollModel;
import games.strategy.ui.ImageScrollerSmallView;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.image.BufferedImage;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.triplea.java.Interruptibles;

final class MapPanelTest {
  private final AtomicBoolean gameEnded = new AtomicBoolean();

  /** Counts the turns of the scroll loop, which asks for the scroll speed in each one. */
  private final AtomicInteger scrollSteps = new AtomicInteger();

  private final ImageScrollModel model = mock(ImageScrollModel.class);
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
            model,
            () -> {
              scrollSteps.incrementAndGet();
              return 1;
            });
    // stops the timer for scrolling at the map's edge, which fails without a display
    for (final MouseListener listener : mapPanel.getMouseListeners()) {
      listener.mouseExited(newMouseEvent(MouseEvent.NOBUTTON));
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

  @Test
  void cardSiteHasTheOutlineOfATerritoryAcrossTheMapEdgeInOnePiece() {
    final Territory seaZone = mock(Territory.class);
    // not the one of the panel, which draws the tiles from it on another thread
    final MapData mapData = mock(MapData.class);
    when(mapData.scrollWrapX()).thenReturn(true);
    when(model.getMaxWidth()).thenReturn(5000);
    when(mapData.getCenter(seaZone)).thenReturn(new Point(100, 150));
    final Polygon atTheLeftEdge =
        new Polygon(new int[] {0, 200, 200, 0}, new int[] {0, 0, 300, 300}, 4);
    final Polygon atTheRightEdge =
        new Polygon(new int[] {4800, 5000, 5000, 4800}, new int[] {0, 0, 300, 300}, 4);
    when(mapData.getPolygons(seaZone)).thenReturn(List.of(atTheLeftEdge, atTheRightEdge));

    final Shape outline = mapPanel.newCardSite(seaZone, mapData, List.of()).outline();

    assertThat(outline.getBounds()).isEqualTo(new Rectangle(-200, 0, 400, 300));
  }

  @Test
  void whoeverWaitsForAClickGoesBeforeTheOverlay() {
    final MapOverlay overlay = mock(MapOverlay.class);
    when(overlay.isActive()).thenReturn(true);
    mapPanel.setOverlay(overlay);
    final MapSelectionListener waiting = mock(MapSelectionListener.class);

    mapPanel.addMapSelectionListener(waiting);
    release(MouseEvent.BUTTON1);
    verify(overlay).mouseTaken();
    verify(overlay, never()).mouseReleased(any(), any(), any());

    mapPanel.removeMapSelectionListener(waiting);
    release(MouseEvent.BUTTON1);
    verify(overlay).mouseReleased(any(), any(), any());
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
}
