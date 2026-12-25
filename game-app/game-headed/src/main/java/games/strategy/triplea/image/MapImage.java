package games.strategy.triplea.image;

import games.strategy.triplea.Constants;
import games.strategy.triplea.ResourceLoader;
import games.strategy.triplea.settings.ExternalSetting;
import games.strategy.ui.Util;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URL;
import java.util.Arrays;
import javax.imageio.ImageIO;
import lombok.Getter;

/**
 * Responsible for drawing countries on the map. Is not responsible for drawing things on top of the
 * map, such as units, routes etc.
 */
@Getter
public class MapImage {
  public static final String FONT_FAMILY_DEFAULT = "Arial";

  public static final ExternalSetting<Integer> fontSize =
      ExternalSetting.ofInt(MapImage.class, "PROPERTY_MAP_FONT_SIZE", 12);
  public static final ExternalSetting<Integer> territoryTextColor =
      colorSetting("PROPERTY_TERRITORY_NAME_AND_PU_AND_COMMENT_COLOR", Color.BLACK);
  public static final ExternalSetting<Integer> unitCountColor =
      colorSetting("PROPERTY_UNIT_COUNT_COLOR", Color.WHITE);
  public static final ExternalSetting<Integer> unitCountOutline =
      colorSetting("PROPERTY_UNIT_COUNT_OUTLINE", Color.BLACK);
  public static final ExternalSetting<Integer> factoryDamageColor =
      colorSetting("PROPERTY_UNIT_FACTORY_DAMAGE_COLOR", Color.BLACK);
  public static final ExternalSetting<Integer> factoryDamageOutline =
      colorSetting("PROPERTY_UNIT_FACTORY_DAMAGE_OUTLINE", Color.LIGHT_GRAY);
  public static final ExternalSetting<Integer> hitDamageColor =
      colorSetting("PROPERTY_UNIT_HIT_DAMAGE_COLOR", Color.BLACK);
  public static final ExternalSetting<Integer> hitDamageOutline =
      colorSetting("PROPERTY_UNIT_HIT_DAMAGE_OUTLINE", Color.LIGHT_GRAY);

  private static volatile Font mapFont = newMapFont(fontSize.getValueOrThrow());

  private final BufferedImage smallMapImage;

  private static ExternalSetting<Integer> colorSetting(final String key, final Color color) {
    return ExternalSetting.ofInt(MapImage.class, key, color.getRGB());
  }

  private static Font newMapFont(final int size) {
    return new Font(FONT_FAMILY_DEFAULT, Font.BOLD, size);
  }

  public static Font getPropertyMapFont() {
    final int size = fontSize.getValueOrThrow();
    if (mapFont.getSize() != size) {
      mapFont = newMapFont(size);
    }
    return mapFont;
  }

  public static Color getPropertyTerritoryNameAndPuAndCommentColor() {
    return new Color(territoryTextColor.getValueOrThrow());
  }

  public static Color getPropertyUnitCountColor() {
    return new Color(unitCountColor.getValueOrThrow());
  }

  public static Color getPropertyUnitCountOutline() {
    return new Color(unitCountOutline.getValueOrThrow());
  }

  public static Color getPropertyUnitFactoryDamageColor() {
    return new Color(factoryDamageColor.getValueOrThrow());
  }

  public static Color getPropertyUnitFactoryDamageOutline() {
    return new Color(factoryDamageOutline.getValueOrThrow());
  }

  public static Color getPropertyUnitHitDamageColor() {
    return new Color(hitDamageColor.getValueOrThrow());
  }

  public static Color getPropertyUnitHitDamageOutline() {
    return new Color(hitDamageOutline.getValueOrThrow());
  }

  public MapImage(final ResourceLoader loader) {
    final Image smallFromFile =
        loadImage(loader, Constants.SMALL_MAP_FILENAME, Constants.SMALL_MAP_EXTENSIONS);
    smallMapImage =
        Util.newImage(smallFromFile.getWidth(null), smallFromFile.getHeight(null), false);
    final Graphics g = smallMapImage.getGraphics();
    g.drawImage(smallFromFile, 0, 0, null);
    g.dispose();
    smallFromFile.flush();
  }

  private static Image loadImage(
      final ResourceLoader loader, final String name, final String[] extensions) {
    URL mapFileUrl = null;
    for (final String extension : extensions) {
      mapFileUrl = loader.getResource(name + "." + extension);
      if (mapFileUrl != null) {
        break;
      }
    }
    if (mapFileUrl == null) {
      throw new IllegalStateException(
          "File not found: " + name + " with extensions: " + Arrays.toString(extensions));
    }
    try {
      return ImageIO.read(mapFileUrl);
    } catch (final IOException e) {
      throw new IllegalStateException(e);
    }
  }
}
