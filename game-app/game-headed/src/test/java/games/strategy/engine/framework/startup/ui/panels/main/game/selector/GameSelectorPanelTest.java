package games.strategy.engine.framework.startup.ui.panels.main.game.selector;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.properties.BooleanProperty;
import games.strategy.engine.data.properties.NumberProperty;
import games.strategy.engine.framework.startup.ui.FileBackedGamePropertiesCache;
import games.strategy.engine.framework.startup.ui.FileBackedGamePropertiesCache.Scope;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GameSelectorPanelTest extends AbstractClientSettingTestCase {
  @TempDir private Path folder;
  private final GameSelectorModel model = new GameSelectorModel();

  /** Without the host's map the launch fails, so a player who joined must be able to get it. */
  @Test
  void playerWhoJoinedAHostCanOnlyDownloadMaps() throws Exception {
    model.setCanSelect(false);

    assertThat(shownButtons()).containsExactly("Download Maps");
  }

  @Test
  void playerWhoPicksTheGameCanAlsoSelectOne() throws Exception {
    model.setCanSelect(true);

    assertThat(shownButtons()).containsExactly("Select Game", "Saved Game", "Download Maps");
  }

  @Test
  void newGameOpensWithTheOptionsItWasLastPlayedWith() throws Exception {
    final GameSelectorPanel panel = newPanelShowingLoadedGames();
    final GameData played = newGame();
    load(played);
    setOption(played, "Low Luck", true);
    panel.rememberGameOptions();
    final GameData reopened = newGame();

    load(reopened);

    assertThat(reopened.getProperties().get("Low Luck", false)).isTrue();
  }

  @Test
  void savedGameKeepsItsOwnOptions() throws Exception {
    final GameSelectorPanel panel = newPanelShowingLoadedGames();
    final GameData played = newGame();
    load(played);
    setOption(played, "Low Luck", true);
    panel.rememberGameOptions();
    final GameData saved = newGame();
    saved.setSaveGameFileName("round 3.tsvg");

    load(saved);

    assertThat(saved.getProperties().get("Low Luck", true)).isFalse();
  }

  @Test
  void optionsOfASavedGameAreNotRemembered() throws Exception {
    final GameSelectorPanel panel = newPanelShowingLoadedGames();
    final GameData saved = newGame();
    saved.setSaveGameFileName("round 3.tsvg");
    load(saved);
    setOption(saved, "Low Luck", true);

    panel.rememberGameOptions();

    final GameData reopened = newGame();
    load(reopened);
    assertThat(reopened.getProperties().get("Low Luck", true)).isFalse();
  }

  /** A bid is one player's handicap, so it must not reach the opponents in a hosted game. */
  @Test
  void leavingTheLocalScreenPutsBidsBackAndKeepsTheOtherOptions() throws Exception {
    final GameSelectorPanel panel = newPanelShowingLoadedGames();
    panel.setOptionScope(Scope.ALL);
    final GameData gameData = newGame();
    load(gameData);
    setOption(gameData, "Germans bid", 5);
    setOption(gameData, "Low Luck", true);

    panel.setOptionScope(Scope.SHARED);

    assertThat(gameData.getProperties().get("Germans bid", -1)).isZero();
    assertThat(gameData.getProperties().get("Low Luck", false)).isTrue();
  }

  /** Whether or not other bids are remembered from an earlier game. */
  @ParameterizedTest
  @ValueSource(ints = {0, 7})
  void bidSetBeforeLeavingTheLocalScreenIsBackWithIt(final int rememberedBid) throws Exception {
    final GameSelectorPanel panel = newPanelShowingLoadedGames();
    panel.setOptionScope(Scope.ALL);
    final GameData gameData = newGame();
    load(gameData);
    setOption(gameData, "Germans bid", rememberedBid);
    panel.rememberGameOptions();
    setOption(gameData, "Germans bid", 5);

    panel.setOptionScope(Scope.SHARED);
    panel.setOptionScope(Scope.ALL);

    assertThat(gameData.getProperties().get("Germans bid", -1)).isEqualTo(5);
  }

  @Test
  void openingTheLocalScreenLoadsTheRememberedBids() throws Exception {
    final GameSelectorPanel panel = newPanelShowingLoadedGames();
    panel.setOptionScope(Scope.ALL);
    final GameData played = newGame();
    load(played);
    setOption(played, "Germans bid", 5);
    panel.rememberGameOptions();
    panel.setOptionScope(Scope.SHARED);
    final GameData reopened = newGame();
    load(reopened);

    panel.setOptionScope(Scope.ALL);

    assertThat(reopened.getProperties().get("Germans bid", -1)).isEqualTo(5);
  }

  private GameSelectorPanel newPanelShowingLoadedGames() {
    // the header looks here for the map picture
    ClientSetting.mapFolderOverride.setValue(folder);
    final GameSelectorPanel panel =
        new GameSelectorPanel(model, new FileBackedGamePropertiesCache(folder));
    model.addObserver(panel);
    return panel;
  }

  /** A game with one player, Germans, whose options are off and zero. */
  private static GameData newGame() {
    final GameData gameData = new GameData();
    gameData.setGameName("Big World");
    gameData.getPlayerList().addPlayerId(new GamePlayer("Germans", gameData));
    gameData.getProperties().addEditableProperty(new BooleanProperty("Low Luck", null, false));
    gameData
        .getProperties()
        .addEditableProperty(new NumberProperty("Germans bid", null, 100, 0, 0));
    return gameData;
  }

  private void load(final GameData gameData) throws Exception {
    model.setGameData(gameData);
    // the option editors are built on the event dispatch thread
    SwingUtilities.invokeAndWait(() -> {});
  }

  private static void setOption(final GameData gameData, final String name, final Object value) {
    gameData.getProperties().getEditablePropertiesByName().get(name).validateAndSet(value);
  }

  private List<String> shownButtons() throws Exception {
    final GameSelectorPanel panel = new GameSelectorPanel(model);
    // the panel updates its buttons on the event dispatch thread
    SwingUtilities.invokeAndWait(() -> {});
    return shownDescendants(panel)
        .filter(JButton.class::isInstance)
        .map(button -> ((JButton) button).getText())
        .toList();
  }

  private static Stream<Component> shownDescendants(final Container container) {
    return Stream.of(container.getComponents())
        .filter(Component::isVisible)
        .flatMap(
            child ->
                Stream.concat(
                    Stream.of(child),
                    child instanceof Container parent ? shownDescendants(parent) : Stream.empty()));
  }
}
