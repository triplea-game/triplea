package org.triplea.map.description.file;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;

class MapDescriptionYamlTest {

  @ParameterizedTest
  @MethodSource
  void isValid(final MapDescriptionYaml mapDescriptionYaml) {
    assertThat(mapDescriptionYaml.isValid(Path.of(""))).isTrue();
  }

  @SuppressWarnings("unused")
  static List<MapDescriptionYaml> isValid() {
    return List.of(
        MapDescriptionYaml.builder()
            .yamlFileLocation(Path.of("/path/on/disk/map.yml"))
            .mapName("map name")
            .mapGameList(
                List.of(
                    MapDescriptionYaml.MapGame.builder() //
                        .gameName("game name")
                        .xmlFileName("path.xml")
                        .build()))
            .build());
  }

  @Test
  void getGameXmlPathByGameName() throws Exception {
    final Path mapFolder =
        Path.of(
            MapDescriptionYamlTest.class.getClassLoader().getResource("map_yml_example").toURI());
    final Path ymlFile = mapFolder.resolve(MapDescriptionYaml.MAP_YAML_FILE_NAME);

    final MapDescriptionYaml mapDescriptionYaml =
        MapDescriptionYaml.fromFile(ymlFile)
            .orElseThrow(
                () -> new IllegalStateException("Unexpected failure to parse map.yml file"));

    final Optional<Path> gameFilePath = mapDescriptionYaml.getGameXmlPathByGameName("Great Game");
    assertThat(gameFilePath)
        .contains(mapFolder.resolve("games").resolve("game1").resolve("game-file.xml"));
  }

  /** The game client shows each log message of level 'warn' or above to the player in a dialog. */
  @Test
  void getGameXmlPathByGameNameLogsNoWarningForUnlistedGame() throws Exception {
    final Path ymlFile =
        Path.of(
            MapDescriptionYamlTest.class
                .getClassLoader()
                .getResource("map_yml_example/map.yml")
                .toURI());
    final MapDescriptionYaml mapDescriptionYaml =
        MapDescriptionYaml.fromFile(ymlFile).orElseThrow();
    final Logger logger = (Logger) LoggerFactory.getLogger(MapDescriptionYaml.class);
    final ListAppender<ILoggingEvent> warnings = new ListAppender<>();
    warnings.start();
    logger.setLevel(Level.WARN);
    logger.addAppender(warnings);

    try {
      assertThat(mapDescriptionYaml.getGameXmlPathByGameName("Unlisted Game")).isEmpty();
      assertThat(warnings.list).isEmpty();
    } finally {
      logger.detachAppender(warnings);
      logger.setLevel(null);
    }
  }

  @Test
  void findGameNameFromXmlFileName_PositiveCase() {
    final MapDescriptionYaml mapDescriptionYaml =
        MapDescriptionYaml.builder()
            .yamlFileLocation(Path.of("/path/on/disk/map.yml"))
            .mapName("map name")
            .mapGameList(
                List.of(
                    MapDescriptionYaml.MapGame.builder() //
                        .gameName("game name")
                        .xmlFileName("path.xml")
                        .build()))
            .build();

    final Optional<String> gameName =
        mapDescriptionYaml.findGameNameFromXmlFileName(Path.of("/root/path.xml"));

    assertThat(gameName).contains("game name");
  }

  @Test
  void findGameNameFromXmlFileName_NegativeCase() {
    final MapDescriptionYaml mapDescriptionYaml =
        MapDescriptionYaml.builder()
            .yamlFileLocation(Path.of("/path/on/disk/map.yml"))
            .mapName("map name")
            .mapGameList(
                List.of(
                    MapDescriptionYaml.MapGame.builder() //
                        .gameName("game name")
                        .xmlFileName("path.xml")
                        .build()))
            .build();

    assertThat(mapDescriptionYaml.findGameNameFromXmlFileName(Path.of("DNE.xml"))).isEmpty();
  }
}
