package games.strategy.engine.framework;

import static java.util.function.Predicate.not;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Checks the resource files of {@link I18n} against each other and against the code. */
class I18nResourcesTest {
  private static final Path RESOURCES = Path.of("../game-core/src/main/resources/i18n");
  private static final List<Path> SOURCES =
      List.of(
          Path.of("../game-core/src/main/java"),
          Path.of("../ai/src/main/java"),
          Path.of("../game-headless/src/main/java"),
          Path.of("src/main/java"));
  private static final Pattern PLACEHOLDER =
      Pattern.compile("%(\\d+\\$)?[-#+ 0,(]*\\d*(\\.\\d+)?\\w");

  @Test
  void codeAndEnglishTextsHaveTheSameKeys() throws IOException {
    final Set<String> areas =
        files(RESOURCES, ".properties")
            .map(file -> file.getFileName().toString().replaceAll("(_.*)?\\.properties", ""))
            .collect(Collectors.toSet());
    final Pattern key = Pattern.compile("\"((" + String.join("|", areas) + ")\\.[\\w.]+)\"");
    final Set<String> usedKeys = new TreeSet<>();
    for (final Path source : SOURCES) {
      for (final Path file : files(source, ".java").toList()) {
        key.matcher(Files.readString(file)).results().map(r -> r.group(1)).forEach(usedKeys::add);
      }
    }

    // GamePropertyNames adds the name of a property to this, see GamePropertyNamesTest
    final String propertyPrefix = "settings.GameProperty.";
    usedKeys.remove(propertyPrefix);

    assertThat(texts("").keySet())
        .filteredOn(not(k -> k.startsWith(propertyPrefix)))
        .containsExactlyInAnyOrderElementsOf(usedKeys);
  }

  @ParameterizedTest
  @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "ENGLISH")
  void translationsMatchTheEnglishTexts(final Language language) throws IOException {
    final Map<String, String> english = texts("");
    final Map<String, String> translations = texts("_" + language.getResourceLocale());

    assertThat(english.keySet()).containsAll(translations.keySet());
    translations.forEach(
        (key, translation) -> {
          assertThat(translation).as(key).isNotBlank();
          assertThat(placeholders(translation))
              .as("placeholders of " + key)
              .isEqualTo(placeholders(english.get(key)));
        });
  }

  /** Placeholders by position, so that a translation can reorder them as "%2$s ... %1$s". */
  private static Map<Integer, String> placeholders(final String text) {
    final Map<Integer, String> placeholders = new TreeMap<>();
    int position = 0;
    for (final MatchResult match : PLACEHOLDER.matcher(text.replace("%%", "")).results().toList()) {
      final String index = match.group(1);
      placeholders.put(
          index == null ? ++position : Integer.parseInt(index.substring(0, index.length() - 1)),
          index == null ? match.group() : match.group().replace(index, ""));
    }
    return placeholders;
  }

  private static Map<String, String> texts(final String languageSuffix) throws IOException {
    final Map<String, String> texts = new TreeMap<>();
    final Set<String> duplicates = new HashSet<>();
    for (final Path file :
        files(RESOURCES, languageSuffix + ".properties")
            .filter(not(f -> languageSuffix.isEmpty() && f.getFileName().toString().contains("_")))
            .toList()) {
      final String area = file.getFileName().toString().replaceAll("(_.*)?\\.properties", "");
      final Properties properties =
          new Properties() {
            private static final long serialVersionUID = 1L;

            @Override
            public synchronized Object put(final Object key, final Object value) {
              if (containsKey(key)) {
                duplicates.add((String) key);
              }
              return super.put(key, value);
            }
          };
      try (Reader reader = Files.newBufferedReader(file)) {
        properties.load(reader);
      }
      assertThat(properties.stringPropertyNames())
          .as(file.toString())
          .allMatch(key -> key.startsWith(area + "."));
      properties.stringPropertyNames().forEach(k -> texts.put(k, properties.getProperty(k)));
    }
    assertThat(duplicates).as("duplicate keys").isEmpty();
    return texts;
  }

  private static Stream<Path> files(final Path folder, final String suffix) throws IOException {
    try (Stream<Path> files = Files.walk(folder)) {
      return files.filter(file -> file.toString().endsWith(suffix)).toList().stream();
    }
  }
}
