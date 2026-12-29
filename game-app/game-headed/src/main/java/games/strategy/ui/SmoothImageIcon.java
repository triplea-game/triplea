package games.strategy.ui;

import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import javax.swing.ImageIcon;

/** An {@link ImageIcon} that stays smooth when display scaling enlarges it. */
public class SmoothImageIcon extends ImageIcon {
  private static final long serialVersionUID = 4120931846527730518L;

  public SmoothImageIcon() {}

  public SmoothImageIcon(final Image image) {
    super(image);
  }

  @Override
  public synchronized void paintIcon(
      final Component c, final Graphics g, final int x, final int y) {
    final Graphics2D smoothGraphics = (Graphics2D) g.create();
    try {
      Util.smoothScaledImages(smoothGraphics);
      super.paintIcon(c, smoothGraphics, x, y);
    } finally {
      smoothGraphics.dispose();
    }
  }
}
