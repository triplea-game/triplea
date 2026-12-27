package games.strategy.triplea.ui.screen;

import games.strategy.engine.data.GameData;
import games.strategy.triplea.ui.mapdata.MapData;
import games.strategy.triplea.ui.screen.drawable.IDrawable;
import games.strategy.triplea.ui.screen.drawable.MapTileDrawable;
import games.strategy.ui.Util;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;
import lombok.Getter;

/** Responsible for rendering a single map tile. */
public class Tile {
  private volatile boolean isDirty = true;
  private final AtomicBoolean isDrawing = new AtomicBoolean(false);

  /**
   * Current de facto immutable state of this tile. Null until {@link #drawImage} has rendered the
   * tile at least once; callers must skip drawing when null.
   */
  @Getter @Nullable private Image image;

  @Getter private final Rectangle bounds;
  private final Object mutex = new Object();
  private final Queue<IDrawable> contents = new PriorityQueue<>();

  Tile(final Rectangle bounds) {
    this.bounds = bounds;
  }

  public boolean needsRedraw() {
    return isDirty && !isDrawing.get();
  }

  /** Returns the image representing this tile, re-rendering it first if the tile is dirty. */
  public void drawImage(final GameData data, final MapData mapData) {
    if (isDirty && !isDrawing.getAndSet(true)) {
      final Image backImage = Util.newImage(bounds.width, bounds.height, true);
      final Graphics2D g = (Graphics2D) backImage.getGraphics();
      g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
      g.setRenderingHint(
          RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY);
      g.setRenderingHint(
          RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
      g.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      draw(g, data, mapData);
      g.dispose();
      image = backImage;
      isDrawing.set(false);
    }
  }

  private void draw(final Graphics2D g, final GameData data, final MapData mapData) {
    final AffineTransform original = g.getTransform();
    // clear
    g.setColor(Color.BLACK);
    g.fill(new Rectangle(0, 0, bounds.width, bounds.height));
    final Queue<IDrawable> queue;
    synchronized (mutex) {
      queue = new PriorityQueue<>(contents);
      // A change made from here on needs another redraw.
      isDirty = false;
    }
    // Not under the mutex: threads that change this tile hold the game data lock already.
    while (!queue.isEmpty()) {
      draw(queue.remove(), bounds, data, g, mapData);
      // Make sure we don't mess up other draws
      g.setTransform(original);
    }
  }

  /**
   * Locks the game data for one drawable at a time, and not at all for map images: they load slowly
   * and don't read it, and the UI thread often waits for this lock.
   */
  static void draw(
      final IDrawable drawable,
      final Rectangle bounds,
      final GameData data,
      final Graphics2D g,
      final MapData mapData) {
    if (drawable instanceof MapTileDrawable) {
      drawable.draw(bounds, data, g, mapData);
      return;
    }
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      drawable.draw(bounds, data, g, mapData);
    }
  }

  void addDrawables(final Collection<IDrawable> drawables) {
    drawables.forEach(this::addDrawable);
  }

  void addDrawable(final IDrawable d) {
    synchronized (mutex) {
      contents.add(d);
      isDirty = true;
    }
  }

  void removeDrawables(final Collection<IDrawable> c) {
    synchronized (mutex) {
      contents.removeAll(c);
      isDirty = true;
    }
  }

  void clear() {
    synchronized (mutex) {
      contents.clear();
      isDirty = true;
    }
  }

  List<IDrawable> getDrawables() {
    synchronized (mutex) {
      return new ArrayList<>(contents);
    }
  }
}
