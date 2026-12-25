package games.strategy.triplea.image;

import games.strategy.triplea.ResourceLoader;
import games.strategy.triplea.image.BlendComposite.BlendingMode;
import games.strategy.triplea.settings.ExternalSetting;
import games.strategy.ui.Util;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.Transparency;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URL;
import java.util.Locale;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import lombok.extern.slf4j.Slf4j;

/** A factory for creating the base tile images used to render a map. */
@Slf4j
public final class TileImageFactory {
  public static final ExternalSetting<Boolean> showReliefImages =
      ExternalSetting.ofBoolean(TileImageFactory.class, "ShowRelief2", true);
  public static final ExternalSetting<Boolean> showMapBlends =
      ExternalSetting.ofBoolean(TileImageFactory.class, "ShowBlends", false);
  private static final String SHOW_MAP_BLEND_MODE = "BlendMode";
  private static String showMapBlendMode;
  private static final String SHOW_MAP_BLEND_ALPHA = "BlendAlpha";
  private static float showMapBlendAlpha;
  private ResourceLoader resourceLoader;

  static {
    final Preferences prefs = Preferences.userNodeForPackage(TileImageFactory.class);
    showMapBlendMode = prefs.get(SHOW_MAP_BLEND_MODE, "normal");
    showMapBlendAlpha = prefs.getFloat(SHOW_MAP_BLEND_ALPHA, 1.0f);
  }

  public static boolean getShowReliefImages() {
    return showReliefImages.getValueOrThrow();
  }

  public static boolean getShowMapBlends() {
    return showMapBlends.getValueOrThrow();
  }

  private static String getShowMapBlendMode() {
    return showMapBlendMode.toUpperCase(Locale.ENGLISH);
  }

  private static float getShowMapBlendAlpha() {
    return showMapBlendAlpha;
  }

  public static void setShowMapBlendMode(final String showMapBlendMode) {
    TileImageFactory.showMapBlendMode = showMapBlendMode;
    final Preferences prefs = Preferences.userNodeForPackage(TileImageFactory.class);
    prefs.put(SHOW_MAP_BLEND_MODE, TileImageFactory.showMapBlendMode);
    try {
      prefs.flush();
    } catch (final BackingStoreException ex) {
      log.error("failed to save value: " + showMapBlendMode, ex);
    }
  }

  public static void setShowMapBlendAlpha(final float showMapBlendAlpha) {
    TileImageFactory.showMapBlendAlpha = showMapBlendAlpha;
    final Preferences prefs = Preferences.userNodeForPackage(TileImageFactory.class);
    prefs.putFloat(SHOW_MAP_BLEND_ALPHA, TileImageFactory.showMapBlendAlpha);
    try {
      prefs.flush();
    } catch (final BackingStoreException ex) {
      log.error("failed to save value: " + showMapBlendAlpha, ex);
    }
  }

  public void setResourceLoader(final ResourceLoader loader) {
    resourceLoader = loader;
  }

  public @Nullable Image getBaseTile(final int x, final int y) {
    final String fileName = getBaseTileImageName(x, y);
    if (resourceLoader.getResource(fileName) == null) {
      return null;
    }
    return getImage(fileName, false);
  }

  private static String getBaseTileImageName(final int x, final int y) {
    // we are loading with a class loader now, use /
    return "baseTiles" + "/" + x + "_" + y + ".png";
  }

  private @Nullable Image getImage(final String fileName, final boolean transparent) {
    final URL url = resourceLoader.getResource(fileName);

    if ((!getShowMapBlends() || !getShowReliefImages() || !transparent) && url == null) {
      return null;
    }
    return (getShowMapBlends() && getShowReliefImages() && transparent)
        ? loadBlendedImage(fileName)
        : loadUnblendedImage(url, transparent);
  }

  public Image getReliefTile(final int a, final int b) {
    final String fileName = getReliefTileImageName(a, b);
    return getImage(fileName, true);
  }

  private static String getReliefTileImageName(final int x, final int y) {
    // we are loading with a class loader now, use /
    return "reliefTiles" + "/" + x + "_" + y + ".png";
  }

  /** This method produces a blank white tile for use in blending. */
  private static BufferedImage makeMissingBaseTile(final BufferedImage input) {
    final BufferedImage compatibleImage =
        newCompatibleImage(input.getWidth(null), input.getHeight(null));
    final Graphics2D g2 = compatibleImage.createGraphics();
    g2.fillRect(0, 0, input.getWidth(null), input.getHeight(null));
    g2.drawImage(compatibleImage, 0, 0, null);
    g2.dispose();
    return compatibleImage;
  }

  private Image loadBlendedImage(final String fileName) {
    BufferedImage reliefFile = null;
    BufferedImage baseFile = null;
    // The relief tile
    final String reliefFileName = fileName.replace("baseTiles", "reliefTiles");
    final URL urlRelief = resourceLoader.getResource(reliefFileName);
    // The base tile
    final String baseFileName = fileName.replace("reliefTiles", "baseTiles");
    final URL urlBase = resourceLoader.getResource(baseFileName);
    // blank relief tile
    final String blankReliefFileName = "reliefTiles/blank_relief.png";
    final URL urlBlankRelief = resourceLoader.getResource(blankReliefFileName);

    // Get buffered images
    try {
      if (urlRelief != null) {
        reliefFile = loadCompatibleImage(urlRelief);
      }
      if (urlBase != null) {
        baseFile = loadCompatibleImage(urlBase);
      }
    } catch (final IOException e) {
      log.error("Failed to load one or more images: " + urlRelief + ", " + urlBase, e);
    }

    // This does the blend
    final float alpha = getShowMapBlendAlpha();
    if (reliefFile == null && urlBlankRelief != null) {
      try {
        reliefFile = loadCompatibleImage(urlBlankRelief);
      } catch (final IOException e) {
        log.error("Failed to load image: " + urlBlankRelief, e);
      }
    }
    // This fixes the blank land territories
    if (baseFile == null && reliefFile != null) {
      baseFile = makeMissingBaseTile(reliefFile);
    }
    /* reversing the to/from files leaves white underlays visible */
    if (reliefFile != null) {
      final BufferedImage blendedImage =
          new BufferedImage(
              reliefFile.getWidth(null), reliefFile.getHeight(null), BufferedImage.TYPE_INT_ARGB);
      final Graphics2D g2 = blendedImage.createGraphics();
      g2.drawImage(reliefFile, 0, 0, null);
      final BlendingMode blendMode = BlendComposite.BlendingMode.valueOf(getShowMapBlendMode());
      final BlendComposite blendComposite = BlendComposite.getInstance(blendMode).derive(alpha);
      g2.setComposite(blendComposite);
      g2.drawImage(baseFile, 0, 0, null);
      return blendedImage;
    }

    return baseFile;
  }

  private Image loadUnblendedImage(final URL imageLocation, final boolean transparent) {
    try {
      final BufferedImage fromFile = ImageIO.read(imageLocation);
      // if we don't copy, drawing the tile to the screen takes significantly longer
      // has something to do with the color model and type of the images
      // some images can be copied quickly to the screen
      // this step is a significant bottle neck in the image drawing process
      // we should try to find a way to avoid it, and load the png directly as the right type
      Image image = Util.newImage(fromFile.getWidth(null), fromFile.getHeight(null), transparent);
      final Graphics2D g = (Graphics2D) image.getGraphics();
      g.drawImage(fromFile, 0, 0, null);
      g.dispose();
      fromFile.flush();
      return image;
    } catch (final IOException e) {
      log.error("Could not load image, url: " + imageLocation, e);
      return new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
    }
  }

  private static BufferedImage loadCompatibleImage(final URL resource) throws IOException {
    final BufferedImage image = ImageIO.read(resource);
    return toCompatibleImage(image);
  }

  private static BufferedImage newCompatibleImage(final int width, final int height) {
    return GraphicsEnvironment.getLocalGraphicsEnvironment()
        .getDefaultScreenDevice()
        .getDefaultConfiguration()
        .createCompatibleImage(width, height, Transparency.TRANSLUCENT);
  }

  private static BufferedImage toCompatibleImage(final BufferedImage image) {
    final BufferedImage compatibleImage = newCompatibleImage(image.getWidth(), image.getHeight());
    final Graphics g = compatibleImage.getGraphics();
    g.drawImage(image, 0, 0, null);
    g.dispose();
    return compatibleImage;
  }
}
