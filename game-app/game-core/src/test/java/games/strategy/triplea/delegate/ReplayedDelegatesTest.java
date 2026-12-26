package games.strategy.triplea.delegate;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.placeDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.xml.TestMapInstaller.installMap;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.framework.GameReplay;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The delegates of a game that is replayed only up to some point can know more than that game. */
class ReplayedDelegatesTest extends AbstractClientSettingTestCase {
  @TempDir private Path mapsFolder;
  private GameData gameData;

  @BeforeEach
  void startGame() throws IOException {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    gameData =
        GameParser.parse(installMap(mapsFolder, "Revised", "revised_test.xml"), false)
            .orElseThrow();
  }

  @Test
  void delegateKeepsStateAboutUnitsThatTheReplayedGameHas() {
    final Unit unit = territory("Germany", gameData).getUnits().iterator().next();
    placeDelegate(gameData).setProduced(Map.of(territory("Germany", gameData), List.of(unit)));

    final GameData replayed = GameReplay.replay(gameData).orElseThrow();

    assertThat(placeDelegate(replayed).getProduced())
        .containsExactly(
            Map.entry(
                territory("Germany", replayed), List.of(replayed.getUnits().get(unit.getId()))));
  }

  @Test
  void delegateThatRefersToLaterUnitsStartsAnew() {
    final List<Unit> laterUnits = infantry(gameData).create(2, germans(gameData));
    placeDelegate(gameData).setProduced(Map.of(territory("Germany", gameData), laterUnits));

    final GameData replayed = GameReplay.replay(gameData).orElseThrow();

    assertThat(placeDelegate(replayed).getProduced()).isEmpty();
  }
}
