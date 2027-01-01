package games.strategy.engine.framework.startup.ui.panels.main.game.selector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import games.strategy.engine.data.GameData;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MapThumbnailTest extends AbstractClientSettingTestCase {
  private static final int HEIGHT = 10;

  @TempDir private Path mapsFolder;
  private final MapThumbnail thumbnail = new MapThumbnail(HEIGHT);

  @Test
  void showsThePictureThatAMapUpdateBrought() throws Exception {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    final Path map = Files.createDirectory(mapsFolder.resolve("map"));
    Files.writeString(
        map.resolve("map.yml"),
"""
map_name: Big World
games:
- game_name: Big World
  file_name: game.xml
""");
    savePicture(map, 10);
    show(newGame());
    await().untilAsserted(() -> assertThat(shownWidth()).isEqualTo(10));

    savePicture(map, 20);
    show(newGame());

    await().untilAsserted(() -> assertThat(shownWidth()).isEqualTo(20));
  }

  private static void savePicture(final Path map, final int width) throws Exception {
    final BufferedImage picture = new BufferedImage(width, HEIGHT, BufferedImage.TYPE_INT_RGB);
    ImageIO.write(picture, "png", map.resolve("preview.png").toFile());
  }

  private static GameData newGame() {
    final GameData gameData = new GameData();
    gameData.setMapName("Big World");
    return gameData;
  }

  private void show(final GameData gameData) throws Exception {
    SwingUtilities.invokeAndWait(() -> thumbnail.showMapOf(gameData));
  }

  private int shownWidth() throws Exception {
    final AtomicInteger width = new AtomicInteger();
    SwingUtilities.invokeAndWait(
        () -> {
          final Icon icon = ((JLabel) thumbnail.getComponent()).getIcon();
          width.set(icon == null ? 0 : icon.getIconWidth());
        });
    return width.get();
  }
}
