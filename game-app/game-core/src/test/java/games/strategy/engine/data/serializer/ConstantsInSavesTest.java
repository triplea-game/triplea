package games.strategy.engine.data.serializer;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.io.Resources;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ConstantsInSavesTest {
  private static final String CONSTANTS_IN_SAVES = "enum-constants-in-saves.txt";

  @Test
  void savesWithAnyConstantStayReadable() throws Exception {
    final Map<String, List<String>> namesByType =
        Resources.readLines(Resources.getResource(CONSTANTS_IN_SAVES), StandardCharsets.UTF_8)
            .stream()
            .collect(
                groupingBy(
                    line -> line.substring(0, line.lastIndexOf('.')),
                    mapping(line -> line.substring(line.lastIndexOf('.') + 1), toList())));

    for (final Map.Entry<String, List<String>> entry : namesByType.entrySet()) {
      assertThat(Class.forName(entry.getKey()).getEnumConstants())
          .extracting(constant -> ((Enum<?>) constant).name())
          .as(
              "Saves have the constants of %s by name. Add a new one to %s. If you renamed one, "
                  + "let the code that reads it from a save accept the old name too.",
              entry.getKey(), CONSTANTS_IN_SAVES)
          .containsExactlyInAnyOrderElementsOf(entry.getValue());
    }
  }
}
