package games.strategy.triplea.ui.screen;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.GameData;
import games.strategy.triplea.ui.UiContext;
import games.strategy.triplea.ui.mapdata.MapData;
import games.strategy.triplea.ui.screen.drawable.BaseMapDrawable;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Rectangle;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class TileTest {
  private final GameData gameData = new GameData();
  private final MapData mapData = mock(MapData.class);
  private final Tile tile = new Tile(new Rectangle(0, 0, 10, 10));

  @Test
  void gameDataCanBeChangedWhileMapImageLoads() {
    tile.addDrawable(
        newMapImage(
            () ->
                CompletableFuture.runAsync(() -> gameData.acquireWriteLock().close())
                    .orTimeout(5, TimeUnit.SECONDS)
                    .join()));

    tile.drawImage(gameData, mapData);

    assertThat(tile.getImage()).as("drawing did not time out waiting for the lock").isNotNull();
  }

  @Test
  void changeMadeDuringDrawingNeedsAnotherRedraw() {
    tile.addDrawable(newMapImage(() -> tile.addDrawable(newMapImage(() -> {}))));

    tile.drawImage(gameData, mapData);

    assertThat(tile.needsRedraw()).as("the added drawable is not in the image yet").isTrue();
  }

  private BaseMapDrawable newMapImage(final Runnable onDraw) {
    return new BaseMapDrawable(0, 0, mock(UiContext.class)) {
      @Override
      protected Image getImage() {
        return null;
      }

      @Override
      public void draw(
          final Rectangle bounds,
          final GameData data,
          final Graphics2D graphics,
          final MapData mapData) {
        onDraw.run();
      }
    };
  }
}
