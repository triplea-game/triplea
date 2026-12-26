package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonParser;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.engine.framework.GameDataManager;
import java.io.IOException;
import java.io.Serializable;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Compares the battles of real games with what is read after writing them as text. */
class BattlesTextSaveTest {
  /**
   * Made by old releases during a battle, which still has to run steps that have no name, or has
   * dice without the player who rolled them.
   */
  private static final Set<String> SAVES_WITH_OLD_BATTLES =
      Set.of(
          "nwo_smalls_ai_game_during_combat.tsvg",
          "revised_during_bombing_raid_after_aa_roll.tsvg",
          "revised_during_casualty_selection.tsvg",
          "revised_during_land_to_land_combat.tsvg");

  @ParameterizedTest
  @MethodSource
  void battlesReadFromTextAreTheSame(final Path saveGame) throws Exception {
    final GameData gameData = GameDataManager.loadGame(saveGame).orElseThrow();
    final GameRefResolver refs = new GameRefResolver(gameData);
    final Serializable state = gameData.getBattleDelegate().saveState();

    final String json = SaverSupport.writeNested(state, refs).toString();
    final Serializable read =
        SaverSupport.readNested(JsonParser.parseString(json).getAsJsonObject(), refs);

    assertThat(
            ObjectGraphDiff.between(
                state,
                read,
                // old saves have them, but nothing uses them
                "DependentBattle.attackingFrom",
                "StrategicBombingRaidBattle.targets"))
        .isEmpty();
  }

  @SuppressWarnings("unused")
  static Collection<Path> battlesReadFromTextAreTheSame() throws IOException {
    return TestDataFileLister.listFilesInTestClasspathDir("save-games").stream()
        .filter(save -> !SAVES_WITH_OLD_BATTLES.contains(save.getFileName().toString()))
        .toList();
  }
}
