package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonParser;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.data.changefactory.ChangeSavers;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.engine.data.serializer.PropertyValues;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.triplea.util.Tuple;

/**
 * Writes the value of every attachment property that a map sets as JSON and reads it back, by
 * itself and in a change of the property.
 */
class AttachmentValuesTest {

  @ParameterizedTest
  @MethodSource
  void valuesSurvive(final Path mapXml) {
    final GameData data = GameParser.parse(mapXml, true).orElseThrow();
    final GameRefResolver refs = new GameRefResolver(data);

    for (final var attachmentAndOptions : data.getAttachmentOrderAndValues()) {
      final IAttachment attachment = attachmentAndOptions.getFirst();
      for (final Tuple<String, String> option : attachmentAndOptions.getSecond()) {
        final Object value;
        try {
          value = attachment.getPropertyOrThrow(option.getFirst()).getValue();
        } catch (final UnsupportedOperationException e) {
          // a few properties can only be set, as they stand for several others
          continue;
        }
        if (value instanceof Collection<?> values
            && values.stream().anyMatch(AttachmentValuesTest::isReplaced)) {
          continue;
        }
        final String json = PropertyValues.write(value, refs).toString();
        final Object read = PropertyValues.read(JsonParser.parseString(json), refs);
        assertThat(ObjectGraphDiff.between(value, read))
            .as(attachment + " " + option.getFirst() + ": " + json)
            .isEmpty();
        // refuses a value of another type than the property has
        ChangeSavers.read(
            ChangeSavers.write(
                ChangeFactory.attachmentPropertyChange(attachment, value, option.getFirst()), refs),
            refs);
      }
    }
  }

  /**
   * Whether the map later defines another attachment with the same name, on the same entity. The
   * first one stays in use where it was mentioned before that, but no name leads to it.
   */
  private static boolean isReplaced(final Object value) {
    return value instanceof IAttachment attachment
        && attachment.getAttachedTo().getAttachment(attachment.getName()) != attachment;
  }

  @SuppressWarnings("unused")
  static Collection<Path> valuesSurvive() throws IOException {
    return TestDataFileLister.listFilesInTestClasspathDir("map-xmls");
  }
}
