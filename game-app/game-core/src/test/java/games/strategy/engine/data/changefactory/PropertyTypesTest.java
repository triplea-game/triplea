package games.strategy.engine.data.changefactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.io.Resources;
import com.google.common.primitives.Primitives;
import com.google.common.reflect.ClassPath;
import games.strategy.engine.data.Attachable;
import games.strategy.engine.data.DefaultAttachment;
import games.strategy.engine.data.DynamicallyModifiable;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MutableProperty;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.StringEntry;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Changes of a property without a setter of its name can be written to a save, but not read back.
 * So this goes through all properties of all units and attachments, and not only those that maps
 * use.
 */
class PropertyTypesTest {
  /** Has every name that a property ever had in a release, with the type of its values. */
  private static final String PROPERTIES_IN_SAVES = "properties-in-saves.txt";

  static List<DynamicallyModifiable> owners() throws IOException {
    final GameData data = TestMapGameData.REVISED.getGameData();
    final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
    final List<DynamicallyModifiable> owners = new ArrayList<>();
    owners.add(data.getUnits().iterator().next());
    ClassPath.from(DefaultAttachment.class.getClassLoader())
        .getTopLevelClasses("games.strategy.triplea.attachments")
        .stream()
        .map(ClassPath.ClassInfo::load)
        .filter(DefaultAttachment.class::isAssignableFrom)
        .filter(type -> !Modifier.isAbstract(type.getModifiers()))
        .forEach(type -> owners.add(newAttachment(type, germans, data)));
    return owners;
  }

  private static DynamicallyModifiable newAttachment(
      final Class<?> type, final Attachable attachedTo, final GameData data) {
    try {
      return (DynamicallyModifiable)
          type.getConstructor(String.class, Attachable.class, GameData.class)
              .newInstance("name", attachedTo, data);
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  @ParameterizedTest
  @MethodSource("owners")
  void valueOfAnotherTypeIsRefusedForEveryProperty(final DynamicallyModifiable owner) {
    assertThat(getPropertyNames(owner))
        .isNotEmpty()
        .allSatisfy(
            property ->
                assertThatThrownBy(() -> PropertyTypes.checkValue(owner, property, new Object()))
                    .isInstanceOf(IllegalArgumentException.class));
  }

  /** Undoing the first change of a property sets the default again, which can be null. */
  @ParameterizedTest
  @MethodSource("owners")
  void defaultValueIsAcceptedForEveryProperty(final DynamicallyModifiable owner) {
    assertThat(getPropertyNames(owner))
        .filteredOn(property -> owner.getPropertyOrThrow(property).isReadWrite())
        .allSatisfy(
            property -> {
              final MutableProperty<?> mutableProperty = owner.getPropertyOrThrow(property);
              assertThatCode(
                      () -> PropertyTypes.checkValue(owner, property, mutableProperty.getValue()))
                  .doesNotThrowAnyException();
            });
  }

  @ParameterizedTest
  @MethodSource("owners")
  void savesWithTheNameOfAnyPropertyStayReadable(final DynamicallyModifiable owner)
      throws IOException {
    assertThat(readPropertiesInSaves(owner).keySet())
        .allSatisfy(
            name ->
                assertThat(
                        owner
                            .getProperty(PropertyTypes.getPresentName(owner, name))
                            .filter(MutableProperty::isReadWrite))
                    .as(
                        "Existing saves change the property %s, and can't be opened without it. "
                            + "If you renamed it, add the old name to PropertyTypes.OLD_NAMES.",
                        name)
                    .isPresent());
  }

  @ParameterizedTest
  @MethodSource("owners")
  void savesWithValuesOfAnyPropertyStayReadable(final DynamicallyModifiable owner)
      throws IOException {
    assertThat(readPropertiesInSaves(owner))
        .allSatisfy(
            (name, valueType) ->
                assertThat(getValueType(owner, PropertyTypes.getPresentName(owner, name)))
                    .as(
                        "Existing saves have values of the old type for the property %s, and can't "
                            + "be opened if it refuses them. If it does, convert them where "
                            + "ChangeSavers reads them.",
                        name)
                    .isEqualTo(valueType));
  }

  @ParameterizedTest
  @MethodSource("owners")
  void listHasEveryPropertyThatSavesCanHave(final DynamicallyModifiable owner) throws IOException {
    assertThat(getPropertyNames(owner))
        .filteredOn(name -> owner.getPropertyOrThrow(name).isReadWrite())
        .extracting(
            name ->
                "%s.%s %s"
                    .formatted(owner.getClass().getSimpleName(), name, getValueType(owner, name)))
        .as("Saves can have these new properties from now on, so add them to the list")
        .isSubsetOf(
            Resources.readLines(
                Resources.getResource(PROPERTIES_IN_SAVES), StandardCharsets.UTF_8));
  }

  /** Returns the types of the values, by the name of the property. */
  private static Map<String, String> readPropertiesInSaves(final DynamicallyModifiable owner)
      throws IOException {
    final String prefix = owner.getClass().getSimpleName() + ".";
    return Resources.readLines(Resources.getResource(PROPERTIES_IN_SAVES), StandardCharsets.UTF_8)
        .stream()
        .filter(line -> line.startsWith(prefix))
        .map(line -> line.substring(prefix.length()).split(" ", 2))
        .collect(Collectors.toMap(parts -> parts[0], parts -> parts[1]));
  }

  private static String getValueType(final DynamicallyModifiable owner, final String property) {
    final Type type = PropertyTypes.getValueType(owner, property);
    return (type instanceof Class<?> c ? Primitives.wrap(c) : type).getTypeName();
  }

  private static List<String> getPropertyNames(final DynamicallyModifiable owner) {
    return Stream.<Class<?>>iterate(owner.getClass(), Objects::nonNull, Class::getSuperclass)
        .flatMap(type -> Stream.concat(Stream.of(type), Stream.of(type.getDeclaredClasses())))
        .flatMap(PropertyTypesTest::getTextsInCode)
        .filter(text -> owner.getProperty(text).isPresent())
        .distinct()
        .toList();
  }

  private static Stream<String> getTextsInCode(final Class<?> type) {
    final String classFile = type.getName().substring(type.getPackageName().length() + 1);
    try (InputStream in = type.getResourceAsStream(classFile + ".class")) {
      return StreamSupport.stream(
              ClassFile.of().parse(in.readAllBytes()).constantPool().spliterator(), false)
          .filter(StringEntry.class::isInstance)
          .map(entry -> ((StringEntry) entry).stringValue());
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
