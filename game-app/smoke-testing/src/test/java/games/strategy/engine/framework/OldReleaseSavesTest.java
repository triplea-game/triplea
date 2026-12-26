package games.strategy.engine.framework;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.history.HistoryNode;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapInstaller;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;

/**
 * Converts saves with a history, most of them of older releases, to text. The converter compares
 * the whole games itself, so this is a second opinion on what a player sees of them.
 */
class OldReleaseSavesTest {
  private static final Path RESOURCES = Path.of("src", "test", "resources");

  @TempDir private static Path mapsFolder;

  @BeforeAll
  static void useOwnMaps() {
    ClientSetting.setPreferences(new MemoryPreferences());
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "2026-12_global_1940_during_g1_noncombat | map-xmls/ww2global40.xml |",
        "2026-12_ww2v2_during_combat_move | map-xmls/ww2v2.xml |",
        "2026-12_ww2v2_during_place | map-xmls/ww2v2.xml |",
        "2026-12_ww2v2_start_of_round_2 | map-xmls/ww2v2.xml |",
        "civil_war_house_divided_during_union_actions_and_operations | map-xmls/Civil_War.xml |",
        "nwo_smalls_ai_game_during_combat | map-xmls/new_world_order_smalls.xml | Lvov",
        "revised_during_bombing_raid_after_aa_roll | map-xmls/ww2v2.xml |",
        "revised_during_casualty_selection | map-xmls/ww2v2.xml | Caucasus",
        "revised_during_land_to_land_combat | map-xmls/ww2v2.xml | West Russia",
        "revisted_start_of_game | map-xmls/ww2v2.xml |",
        "wwii_global_2nd_edition_during_g1_politics"
            + " | maps-of-old-saves/ww2global40_2nd_edition.xml.gz |",
      })
  void convertedGameLooksTheSame(final String save, final String map, final String restartedBattle)
      throws Exception {
    final byte[] javaSave = unzip(RESOURCES.resolve("save-games").resolve(save + ".tsvg"));
    final Path gameXml = install(RESOURCES.resolve(map), OldSaveConverter.findMap(javaSave));
    final List<String> restartedBattles = new ArrayList<>();

    final byte[] textSave = OldSaveConverter.convert(javaSave, gameXml, restartedBattles);

    assertThat(restartedBattles)
        .isEqualTo(restartedBattle == null ? List.of() : List.of(restartedBattle));
    final GameData original = GameDataManager.readJavaSave(new ByteArrayInputStream(javaSave));
    final GameData converted =
        TextGameDataReader.load(new ByteArrayInputStream(textSave), OtherMapVersion.REFUSED);
    assertThat(describePlayers(converted)).isEqualTo(describePlayers(original));
    assertThat(describeTerritories(converted)).isEqualTo(describeTerritories(original));
    assertThat(converted.getSequence().getStep().getName())
        .isEqualTo(original.getSequence().getStep().getName());
    final List<String> history = describeHistory(converted);
    assertThat(history.get(2)).isEqualTo("2 Continued from a save game in the old format");
    history.removeIf(node -> node.equals("2 Continued from a save game in the old format"));
    assertThat(history).isEqualTo(describeHistory(original));
  }

  private static byte[] unzip(final Path file) throws IOException {
    try (InputStream in = new GZIPInputStream(Files.newInputStream(file))) {
      return in.readAllBytes();
    }
  }

  /** Installs a map under the names that it has in the save. */
  private static Path install(final Path xml, final String[] names) throws IOException {
    return TestMapInstaller.installMap(
        mapsFolder,
        names[0],
        names[1],
        xml.toString().endsWith(".gz") ? unzip(xml) : Files.readAllBytes(xml));
  }

  private static List<String> describePlayers(final GameData data) {
    return data.getPlayerList().getPlayers().stream()
        .map(
            player ->
                Stream.of(
                        player.getName(),
                        player.getWhoAmI(),
                        player.getResources(),
                        player.getUnits(),
                        player.getProductionFrontier(),
                        player.getTechAttachment(),
                        getRelationships(player, data))
                    .map(String::valueOf)
                    .toList()
                    .toString())
        .toList();
  }

  private static List<String> getRelationships(final GamePlayer player, final GameData data) {
    return data.getPlayerList().getPlayers().stream()
        .map(other -> data.getRelationshipTracker().getRelationshipType(player, other).getName())
        .toList();
  }

  private static List<String> describeTerritories(final GameData data) {
    return data.getMap().getTerritories().stream()
        .flatMap(
            territory ->
                Stream.concat(
                    Stream.of(territory.getName() + " of " + territory.getOwner().getName()),
                    territory.getUnits().stream()
                        .map(
                            unit ->
                                "%s %s: %d hits, %d damage, moved %s, on %s"
                                    .formatted(
                                        unit,
                                        unit.getId(),
                                        unit.getHits(),
                                        unit.getUnitDamage(),
                                        unit.getAlreadyMoved(),
                                        unit.getTransportedBy()))))
        .toList();
  }

  private static List<String> describeHistory(final GameData data) {
    final HistoryNode root = (HistoryNode) data.getHistory().getRoot();
    final List<String> nodes = new ArrayList<>();
    Collections.list(root.preorderEnumeration()).stream()
        .map(HistoryNode.class::cast)
        .forEach(node -> nodes.add(node.getLevel() + " " + node));
    return nodes;
  }
}
