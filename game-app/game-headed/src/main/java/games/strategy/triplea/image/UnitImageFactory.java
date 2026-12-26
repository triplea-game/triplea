package games.strategy.triplea.image;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.Constants;
import games.strategy.triplea.EngineImageLoader;
import games.strategy.triplea.ResourceLoader;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.TechTracker;
import games.strategy.triplea.ui.mapdata.MapData;
import games.strategy.triplea.util.UnitCategory;
import games.strategy.triplea.util.UnitOwner;
import games.strategy.ui.Util;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import lombok.Builder;
import lombok.Getter;
import lombok.Synchronized;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NonNls;

/** A factory with a thread-safe image cache for creating unit images. */
@Slf4j
public class UnitImageFactory {
  private static final String FILE_NAME_BASE = "units";

  /**
   * Width of all icons. You probably want getUnitImageWidth(), which takes scale factor into
   * account.
   */
  private final int unitIconWidth;

  /**
   * Height of all icons. You probably want getUnitImageHeight(), which takes scale factor into
   * account.
   */
  private final int unitIconHeight;

  private final int unitCounterOffsetWidth;
  private final int unitCounterOffsetHeight;
  // maps Point -> (scaled) image
  private final Map<ImageKey, Image> images = new HashMap<>();
  // maps Point -> (unscaled) Icon
  private final Map<String, ImageIcon> icons = new HashMap<>();
  // Temporary colorized image files used for URLs for html views (e.g. unit stats table).
  private final Map<ImageKey, URL> colorizedTempFiles = new HashMap<>();
  private final List<File> tempFiles = new ArrayList<>();

  /** -- GETTER -- Return the unit scaling factor. */
  // Scaling factor for unit images
  @Getter private final double scaleFactor;

  private final ResourceLoader resourceLoader;
  private final MapData mapData;

  /**
   * Unit group that replaces the map's images, null to use the map's images. Shared with the scaled
   * copies, so panels that hold a copy follow a group change.
   */
  private final AtomicReference<String> unitGroup;

  @Nullable private String unitGroupOfCache;

  public UnitImageFactory(
      final ResourceLoader resourceLoader, final double unitScale, final MapData mapData) {
    this(resourceLoader, unitScale, mapData, (String) null);
  }

  public UnitImageFactory(
      final ResourceLoader resourceLoader,
      final double unitScale,
      final MapData mapData,
      @Nullable final String unitGroup) {
    this(resourceLoader, unitScale, mapData, new AtomicReference<>(unitGroup));
  }

  private UnitImageFactory(
      final ResourceLoader resourceLoader,
      final double unitScale,
      final MapData mapData,
      final AtomicReference<String> unitGroup) {
    unitIconWidth = mapData.getDefaultUnitWidth();
    unitIconHeight = mapData.getDefaultUnitHeight();
    unitCounterOffsetWidth = mapData.getDefaultUnitCounterOffsetWidth();
    unitCounterOffsetHeight = mapData.getDefaultUnitCounterOffsetHeight();
    this.scaleFactor = unitScale;
    this.resourceLoader = resourceLoader;
    this.mapData = mapData;
    this.unitGroup = unitGroup;
    unitGroupOfCache = unitGroup.get();
  }

  public Optional<String> getUnitGroup() {
    return Optional.ofNullable(unitGroup.get());
  }

  @Synchronized
  public void setUnitGroup(@Nullable final String unitGroup) {
    this.unitGroup.set(unitGroup);
    clearCacheIfUnitGroupChanged();
  }

  private void clearCacheIfUnitGroupChanged() {
    if (!Objects.equals(unitGroupOfCache, unitGroup.get())) {
      unitGroupOfCache = unitGroup.get();
      clearCache();
    }
  }

  @Synchronized
  public void clearCache() {
    images.clear();
    icons.clear();
    deleteTempFiles();
    colorizedTempFiles.clear();
  }

  @Synchronized
  public void deleteTempFiles() {
    tempFiles.forEach(File::delete);
    tempFiles.clear();
  }

  @Value
  @Builder
  public static class ImageKey {
    GamePlayer player;
    UnitType type;
    boolean damaged;
    boolean disabled;

    public static ImageKey of(final UnitCategory unit) {
      return ImageKey.builder()
          .player(unit.getOwner())
          .type(unit.getType())
          .damaged(unit.hasDamageOrBombingUnitDamage())
          .disabled(unit.getDisabled())
          .build();
    }

    public static ImageKey of(final UnitOwner holder) {
      return ImageKey.builder().player(holder.getOwner()).type(holder.getType()).build();
    }

    public static ImageKey of(final Unit unit) {
      return ImageKey.builder()
          .player(unit.getOwner())
          .type(unit.getType())
          .damaged(Matches.unitHasTakenSomeBombingUnitDamage().test(unit))
          .disabled(Matches.unitIsDisabled().test(unit))
          .build();
    }

    public String getFullName() {
      return getBaseImageName() + player.getName();
    }

    public String getBaseImageName() {
      final GamePlayer gamePlayer = player;

      StringBuilder name = new StringBuilder(32);
      name.append(type.getName());
      if (!type.getName().endsWith("_hit") && !type.getName().endsWith("_disabled")) {
        final UnitAttachment ua = type.getUnitAttachment();
        if (type.getName().equals(Constants.UNIT_TYPE_AAGUN)) {
          if (TechTracker.hasRocket(gamePlayer) && ua.isRocket()) {
            name = new StringBuilder("rockets");
          }
          if (TechTracker.hasAaRadar(gamePlayer) && Matches.unitTypeIsAaForAnything().test(type)) {
            name.append("_r");
          }
        } else if (ua.isRocket() && Matches.unitTypeIsAaForAnything().test(type)) {
          if (TechTracker.hasRocket(gamePlayer)) {
            name.append("_rockets");
          }
          if (TechTracker.hasAaRadar(gamePlayer)) {
            name.append("_r");
          }
        } else if (ua.isRocket()) {
          if (TechTracker.hasRocket(gamePlayer)) {
            name.append("_rockets");
          }
        } else if (Matches.unitTypeIsAaForAnything().test(type)) {
          if (TechTracker.hasAaRadar(gamePlayer)) {
            name.append("_r");
          }
        }
        if (ua.isAir() && !ua.isStrategicBomber()) {
          if (TechTracker.hasLongRangeAir(gamePlayer)) {
            name.append("_lr");
          }
          if (TechTracker.hasJetFighter(gamePlayer)
              && (ua.getAttack(gamePlayer) > 0 || ua.getDefense(gamePlayer) > 0)) {
            name.append("_jp");
          }
        }
        if (ua.isAir() && ua.isStrategicBomber()) {
          if (TechTracker.hasLongRangeAir(gamePlayer)) {
            name.append("_lr");
          }
          if (TechTracker.hasHeavyBomber(gamePlayer)) {
            name.append("_hb");
          }
        }
        if (ua.getIsFirstStrike()
            && ua.getCanEvade()
            && (ua.getAttack(gamePlayer) > 0 || ua.getDefense(gamePlayer) > 0)
            && TechTracker.hasSuperSubs(gamePlayer)) {
          name.append("_ss");
        }
        if ((type.getName().equals(Constants.UNIT_TYPE_FACTORY) || ua.canProduceUnits())
            && (TechTracker.hasIndustrialTechnology(gamePlayer)
                || TechTracker.hasIncreasedFactoryProduction(gamePlayer))) {
          name.append("_it");
        }
      }
      return name.append(getStateSuffix()).toString();
    }

    /** The name a unit group image goes by: the unit type and its damage, without technologies. */
    public String getUnitGroupImageName() {
      return type.getName() + getStateSuffix();
    }

    private String getStateSuffix() {
      if (disabled) {
        return "_disabled";
      }
      return damaged ? "_hit" : "";
    }
  }

  /** Set the unitScaling factor. */
  public UnitImageFactory withScaleFactor(final double scaleFactor) {
    return this.scaleFactor == scaleFactor
        ? this
        : new UnitImageFactory(resourceLoader, scaleFactor, mapData, unitGroup);
  }

  /** Return the width of scaled units. */
  public int getUnitImageWidth() {
    return (int) (scaleFactor * unitIconWidth);
  }

  /** Return the height of scaled units. */
  public int getUnitImageHeight() {
    return (int) Math.round(scaleFactor * unitIconHeight);
  }

  public int getUnitCounterOffsetWidth() {
    return (int) (scaleFactor * unitCounterOffsetWidth);
  }

  public int getUnitCounterOffsetHeight() {
    return (int) (scaleFactor * unitCounterOffsetHeight);
  }

  @Synchronized
  public boolean hasImage(final ImageKey imageKey) {
    clearCacheIfUnitGroupChanged();
    return images.containsKey(imageKey) || getBaseImageUrl(imageKey).isPresent();
  }

  /**
   * Return the appropriate scaled unit image. If an image cannot be found, a placeholder 'no-image'
   * image is returned.
   */
  @Synchronized
  public Image getImage(final ImageKey imageKey) {
    clearCacheIfUnitGroupChanged();
    return Optional.ofNullable(images.get(imageKey))
        .or(() -> getTransformedScaledImage(imageKey))
        .orElseGet(() -> createNoImageImage(imageKey));
  }

  private Optional<Image> getTransformedScaledImage(final ImageKey imageKey) {
    return getTransformedImage(imageKey)
        .map(
            baseImage -> {
              // We want to scale units according to the given scale factor.
              // We use smooth scaling since the images are cached to allow to take our
              // time in doing the scaling.
              // Image observer is null, since the image should have been guaranteed to
              // be loaded.
              final int baseWidth = baseImage.getWidth(null);
              final int baseHeight = baseImage.getHeight(null);
              final int width = Math.max(1, (int) (baseWidth * scaleFactor));
              final int height = Math.max(1, (int) (baseHeight * scaleFactor));
              final Image scaledImage =
                  baseImage.getScaledInstance(width, height, Image.SCALE_SMOOTH);
              // Ensure the scaling is completed.
              Util.ensureImageLoaded(scaledImage);
              images.put(imageKey, scaledImage);
              return scaledImage;
            });
  }

  private Optional<Image> getTransformedImage(final ImageKey imageKey) {
    return getBaseImageUrl(imageKey)
        .map(imageLocation -> loadImageAndTransform(imageLocation, imageKey));
  }

  private Image createNoImageImage(ImageKey imageKey) {
    BufferedImage image = EngineImageLoader.loadImage(FILE_NAME_BASE, "missing_unit_image.png");
    Color playerColor = mapData.getPlayerColor(imageKey.getPlayer().getName());
    ImageTransformer.colorize(playerColor, image);

    Graphics graphics = image.getGraphics();
    Font font = graphics.getFont();
    graphics.setFont(font.deriveFont(8.0f));
    graphics.setColor(Color.LIGHT_GRAY);
    graphics.drawString(imageKey.getBaseImageName(), 5, 28);
    images.put(imageKey, image);
    return image;
  }

  @VisibleForTesting
  Optional<URL> getBaseImageUrl(final ImageKey imageKey) {
    return getUnitGroupImageUrl(imageKey).or(() -> getMapImageUrl(imageKey));
  }

  // A group replaces the map's images, so it adds no unit the map doesn't draw. A damaged or
  // disabled unit keeps the map's image for that state when the group has none, so the damage
  // still shows. The group's intact piece is used only when the map has none either.
  private Optional<URL> getUnitGroupImageUrl(final ImageKey imageKey) {
    final String playerName = imageKey.getPlayer().getName();
    final String name = imageKey.getUnitGroupImageName();
    return getUnitGroup()
        .filter(
            group ->
                getMapImageUrl(
                        ImageKey.builder()
                            .type(imageKey.getType())
                            .player(imageKey.getPlayer())
                            .build())
                    .isPresent())
        .flatMap(
            group ->
                UnitGroups.findImageUrl(group, playerName, name)
                    .or(
                        () ->
                            getMapImageUrl(imageKey).isPresent()
                                ? Optional.empty()
                                : UnitGroups.findImageUrl(
                                    group, playerName, imageKey.getType().getName())));
  }

  private Optional<URL> getMapImageUrl(final ImageKey imageKey) {
    final String baseImageName = imageKey.getBaseImageName();
    final GamePlayer gamePlayer = imageKey.getPlayer();
    // URL uses '/' not '\'
    @NonNls
    final String fileName =
        FILE_NAME_BASE + "/" + gamePlayer.getName() + "/" + baseImageName + ".png";
    @NonNls final String fileName2 = FILE_NAME_BASE + "/" + baseImageName + ".png";
    URL url = resourceLoader.getResource(fileName, fileName2);
    if (null == url) {
      @NonNls final String assetsfileName = ResourceLoader.getAssetsFileLocation(fileName);
      @NonNls final String assetsfileName2 = ResourceLoader.getAssetsFileLocation(fileName2);
      url = resourceLoader.getResource(assetsfileName, assetsfileName2);
    }
    return Optional.ofNullable(url);
  }

  @Synchronized
  public Optional<URL> getPossiblyTransformedImageUrl(final ImageKey imageKey) {
    clearCacheIfUnitGroupChanged();
    final Optional<URL> url = getBaseImageUrl(imageKey);
    // Group images are fitted to the map's unit size, so they go through a copy too.
    if (url.isEmpty()
        || !(shouldTransformImage(imageKey) || getUnitGroupImageUrl(imageKey).isPresent())) {
      return url;
    }
    return Optional.of(
        colorizedTempFiles.computeIfAbsent(
            imageKey,
            key -> {
              final Image image = loadImageAndTransform(url.get(), key);
              final BufferedImage bufferedImage =
                  image instanceof BufferedImage buffered ? buffered : createImageCopy(image);
              try {
                // Create a temp file that can be used in URLs. Note: JEditorPane doesn't support
                // base64-encoded data: URLs, so we need to actually have a file on disk. We use
                // a cache so that we don't create the same files multiple times.
                File file = Files.createTempFile(key.getFullName(), ".png").toFile();
                // Delete the file on exit.
                file.deleteOnExit();
                tempFiles.add(file);
                ImageIO.write(bufferedImage, "PNG", file);
                return file.toURI().toURL();
              } catch (IOException e) {
                log.error("Failed to create temp file: ", e);
              }
              // Return the non-colorized URL on error.
              return url.get();
            }));
  }

  private Image loadImageAndTransform(URL imageLocation, ImageKey imageKey) {
    Image image = Toolkit.getDefaultToolkit().getImage(imageLocation);
    Util.ensureImageLoaded(image);
    return transformImageIfNeeded(image, imageKey);
  }

  private Image transformImageIfNeeded(Image image, ImageKey imageKey) {
    if (getUnitGroupImageUrl(imageKey).isPresent()) {
      return fitToMapUnitSize(image);
    }
    if (!shouldTransformImage(imageKey)) {
      return image;
    }
    final String playerName = imageKey.getPlayer().getName();
    // Create an image copy so we don't modify the one returned by the toolkit which may be cached.
    image = createImageCopy(image);
    Optional<Color> unitColor = mapData.getUnitColor(playerName);
    if (unitColor.isPresent()) {
      final int brightness = mapData.getUnitBrightness(playerName);
      ImageTransformer.colorize(unitColor.get(), brightness, image);
    }
    if (mapData.shouldFlipUnit(playerName)) {
      ImageTransformer.flipHorizontally(image);
    }
    return image;
  }

  // The map spaces and hit-tests units by its own unit size, whatever size a group's art is.
  private Image fitToMapUnitSize(final Image image) {
    if (image.getWidth(null) == unitIconWidth && image.getHeight(null) == unitIconHeight) {
      return image;
    }
    final Image fitted = image.getScaledInstance(unitIconWidth, unitIconHeight, Image.SCALE_SMOOTH);
    Util.ensureImageLoaded(fitted);
    return fitted;
  }

  private boolean shouldTransformImage(ImageKey imageKey) {
    if (getUnitGroupImageUrl(imageKey).isPresent()) {
      // Unit group images are already drawn in each nation's colors.
      return false;
    }
    if (mapData.ignoreTransformingUnit(imageKey.getType().getName())) {
      return false;
    }
    final String playerName = imageKey.getPlayer().getName();
    return mapData.getUnitColor(playerName).isPresent() || mapData.shouldFlipUnit(playerName);
  }

  private static BufferedImage createImageCopy(Image image) {
    final var copy =
        new BufferedImage(image.getWidth(null), image.getHeight(null), BufferedImage.TYPE_INT_ARGB);
    Graphics g = copy.createGraphics();
    g.drawImage(image, 0, 0, null);
    g.dispose();
    return copy;
  }

  /**
   * Returns the highlight image for the specified unit.
   *
   * @return The highlight image or empty if no base image is available for the specified unit.
   */
  public Image getHighlightImage(final ImageKey imageKey) {
    Image image = getImage(imageKey);
    final BufferedImage highlightedImage =
        Util.newImage(image.getWidth(null), image.getHeight(null), true);
    // copy the real image
    final Graphics2D g = highlightedImage.createGraphics();
    g.drawImage(image, 0, 0, null);
    // we want a highlight only over the area that is not clear
    g.setComposite(AlphaComposite.SrcIn);
    g.setColor(new Color(240, 240, 240, 127));
    g.fillRect(0, 0, image.getWidth(null), image.getHeight(null));
    g.dispose();
    return highlightedImage;
  }

  /** Return an _unscaled_ icon image for a unit. */
  @Synchronized
  public ImageIcon getIcon(final ImageKey imageKey) {
    clearCacheIfUnitGroupChanged();
    final String fullName = imageKey.getFullName();
    ImageIcon icon = icons.get(fullName);
    if (icon == null) {
      icon =
          new ImageIcon(
              getTransformedImage(imageKey).orElseGet(() -> createNoImageImage(imageKey)));
      icons.put(fullName, icon);
    }
    return icon;
  }

  public Dimension getImageDimensions(final ImageKey imageKey) {
    final Image image = getImage(imageKey);
    final int width = (int) (image.getWidth(null) * scaleFactor);
    final int height = (int) (image.getHeight(null) * scaleFactor);
    return new Dimension(width, height);
  }
}
