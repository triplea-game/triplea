package games.strategy.engine.framework.startup.ui.panels.main.game.selector;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.GameData;
import games.strategy.engine.framework.GameDataFileUtils;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.IGame;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.FileDialog;
import java.awt.Frame;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.function.Consumer;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.swing.JOptionPane;
import lombok.Builder;
import org.triplea.swing.FileChooser;
import org.triplea.util.FileNameUtils;

/**
 * Utility class containing swing logic to show a file prompt to user. Used for selecting saved
 * games.
 */
@Builder
public final class GameFileSelector {
  @Nonnull private final Consumer<Path> fileDoesNotExistAction;

  /**
   * Saves the game to a file that the user selects.
   *
   * @return False if the user cancelled the operation.
   */
  public static boolean saveGame(final @Nullable Frame frame, final IGame game) throws IOException {
    final Optional<Path> file = getSaveGameLocation(frame, game.getData());
    if (file.isEmpty()) {
      return false;
    }
    game.saveGame(file.get());
    JOptionPane.showMessageDialog(
        frame,
        I18n.text("setup.GameFileSelector.gameSaved"),
        I18n.text("setup.GameFileSelector.gameSaved"),
        JOptionPane.INFORMATION_MESSAGE);
    return true;
  }

  /**
   * Displays a file chooser dialog for the user to select the file to which the current game should
   * be saved.
   *
   * @param frame The owner of the file chooser dialog; may be {@code null}.
   * @return The file to which the current game should be saved or {@code null} if the user
   *     cancelled the operation.
   */
  public static Optional<Path> getSaveGameLocation(final Frame frame, final GameData gameData) {
    return createFileChooser(frame)
        .mode(FileDialog.SAVE)
        .title(I18n.text("setup.GameFileSelector.save"))
        .fileName(getSaveGameName(gameData))
        .build()
        .chooseFile();
  }

  /**
   * Opens up a UI pop-up allowing user to select a game file. Returns nothing if user closes the
   * pop-up.
   */
  public Optional<Path> selectGameFile(final Frame frame) {
    Optional<Path> path =
        createFileChooser(frame)
            .mode(FileDialog.LOAD)
            .title(I18n.text("setup.GameFileSelector.open"))
            .build()
            .chooseFile();
    if (path.isPresent() && !Files.exists(path.get())) {
      fileDoesNotExistAction.accept(path.get());
      path = Optional.empty();
    }
    return path;
  }

  private static FileChooser.FileChooserBuilder createFileChooser(final Frame frame) {
    return FileChooser.builder()
        .parent(frame)
        .directory(ClientSetting.saveGamesFolderPath.getValueOrThrow())
        .filenameFilter((dir, name) -> GameDataFileUtils.isCandidateFileName(name))
        .fileExtension(GameDataFileUtils.getExtension())
        .confirmReplaceTitle(I18n.text("setup.GameFileSelector.replace.title"))
        .confirmReplaceMessage(I18n.text("setup.GameFileSelector.replace"));
  }

  private static String getSaveGameName(final GameData gameData) {
    return gameData
        .getSaveGameFileName()
        .orElseGet(() -> formatGameName(gameData.getGameName(), LocalDate.now()));
  }

  @VisibleForTesting
  static String formatGameName(final String gameName, final LocalDate now) {
    final String title = FileNameUtils.removeIllegalCharacters(gameName).replace(' ', '-');
    return new StringJoiner("-")
        .add(String.valueOf(now.getYear()))
        .add(String.valueOf(now.getMonthValue()))
        .add(String.valueOf(now.getDayOfMonth()))
        .add(GameDataFileUtils.addExtension(title))
        .toString();
  }
}
