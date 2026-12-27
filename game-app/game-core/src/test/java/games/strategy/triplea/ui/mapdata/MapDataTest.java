package games.strategy.triplea.ui.mapdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import games.strategy.engine.data.GameData;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

final class MapDataTest {
  @Test
  void verifyKeysExplainsThatGameAndMapDoNotMatch() {
    final GameData gameData = TestMapGameData.TEST.getGameData();
    final Set<String> territoriesOfInstalledMap = new HashSet<>(Set.of("canada", "us"));

    assertThatThrownBy(() -> MapData.verifyKeys(gameData, territoriesOfInstalledMap, "centers"))
        .hasMessageContaining("does not match the installed map")
        .hasMessageContaining("No data of type centers for territory: greenland");
  }

  @Nested
  final class GetPropertyTest {
    private static final int DEFAULT_VALUE = 42;
    private static final String NAME = "name";

    private final Properties properties = new Properties();

    private int getProperty() {
      return MapData.getProperty(properties, NAME, () -> DEFAULT_VALUE, Integer::parseInt);
    }

    @Test
    void shouldReturnValueWhenPropertyExists() {
      properties.setProperty(NAME, "76");

      assertThat(getProperty()).isEqualTo(76);
    }

    @Test
    void shouldReturnDefaultValueWhenPropertyDoesNotExist() {
      properties.remove(NAME);

      assertThat(getProperty()).isEqualTo(DEFAULT_VALUE);
    }

    @Test
    void shouldReturnDefaultValueWhenPropertyExistsButIsMalformed() {
      properties.setProperty(NAME, "malformed");

      assertThat(getProperty()).isEqualTo(DEFAULT_VALUE);
    }
  }
}
