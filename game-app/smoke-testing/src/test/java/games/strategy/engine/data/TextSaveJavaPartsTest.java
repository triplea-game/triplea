package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.framework.GameDataManager;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.Test;
import org.triplea.io.IoUtils;

/**
 * Pins the parts of real games that a text save still holds as Java-serialized bytes. A saver for
 * one of them removes it here; the text format is complete when nothing is left.
 *
 * <p>None of the saves has rockets waiting to be fired, which are Java-serialized as well: {@code
 * BattleExtendedDelegateState.rocketHelper}.
 */
class TextSaveJavaPartsTest {
  /**
   * Made by old releases during a battle, which still has to run steps that have no name, or has
   * dice without the player who rolled them. So the game is saved as Java.
   */
  private static final Set<String> SAVES_WITH_OLD_BATTLES =
      Set.of(
          "nwo_smalls_ai_game_during_combat.tsvg",
          "revised_during_bombing_raid_after_aa_roll.tsvg",
          "revised_during_casualty_selection.tsvg",
          "revised_during_land_to_land_combat.tsvg");

  @Test
  void onlyTheseAreStillJava() throws Exception {
    final Set<String> javaParts = new TreeSet<>();
    for (final Path saveGame : TestDataFileLister.listFilesInTestClasspathDir("save-games")) {
      if (SAVES_WITH_OLD_BATTLES.contains(saveGame.getFileName().toString())) {
        continue;
      }
      javaParts.addAll(findJavaParts(saveGame));
    }

    assertThat(javaParts).containsExactly("gameData");
  }

  /** Names each part by the type of the state it is in and the field that holds it. */
  private static Set<String> findJavaParts(final Path saveGame) throws IOException {
    final GameData data = GameDataManager.loadGame(saveGame).orElseThrow();
    final byte[] save = IoUtils.writeToMemory(os -> GameDataManager.saveGameText(os, data));

    final Set<String> javaParts = new TreeSet<>();
    try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(save))) {
      // the first line is not JSON: it names the format and its version
      new String(in.readAllBytes(), StandardCharsets.UTF_8)
          .lines()
          .skip(1)
          .map(line -> JsonParser.parseString(line).getAsJsonObject())
          .forEach(
              section -> addJavaParts(section.get("section").getAsString(), section, javaParts));
    }
    return javaParts;
  }

  private static void addJavaParts(
      final String name, final JsonElement element, final Set<String> javaParts) {
    if (element.isJsonArray()) {
      element.getAsJsonArray().forEach(child -> addJavaParts(name, child, javaParts));
    } else if (element.isJsonObject()) {
      final JsonObject object = element.getAsJsonObject();
      final String parent = object.has("type") ? object.get("type").getAsString() : name;
      object
          .entrySet()
          .forEach(
              field ->
                  addJavaParts(
                      isWrapper(field.getKey()) ? parent : parent + "." + field.getKey(),
                      field.getValue(),
                      javaParts));
    } else if (element.isJsonPrimitive() && isJavaSerialized(element.getAsString())) {
      javaParts.add(name);
    }
  }

  /** Fields around a state, which add nothing to the name of a part. */
  private static boolean isWrapper(final String field) {
    return Set.of("state", "bytes").contains(field);
  }

  /** Recognizes the bytes themselves, so that a part counts even if nothing says it is Java. */
  private static boolean isJavaSerialized(final String value) {
    // the first bytes of any Java serialized stream, in Base64
    return value.startsWith("rO0AB");
  }
}
