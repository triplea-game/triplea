package games.strategy.engine.message;

import com.google.common.reflect.ClassPath;
import games.strategy.triplea.Constants;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Finds every message that game-core's main code can send to another node. */
public final class WireMessageTypes {
  private WireMessageTypes() {}

  public static List<GameMessageType<?>> findAll() {
    final var mainCode = Constants.class.getProtectionDomain().getCodeSource();
    return allClasses().stream()
        .filter(
            info ->
                Stream.of("games.strategy.", "org.triplea.").anyMatch(info.getName()::startsWith))
        .map(ClassPath.ClassInfo::load)
        .filter(GameMessage.class::isAssignableFrom)
        .filter(type -> !Modifier.isAbstract(type.getModifiers()))
        .filter(type -> mainCode.equals(type.getProtectionDomain().getCodeSource()))
        .map(WireMessageTypes::typeOf)
        .collect(Collectors.toList());
  }

  private static Set<ClassPath.ClassInfo> allClasses() {
    try {
      return ClassPath.from(WireMessageTypes.class.getClassLoader()).getAllClasses();
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static GameMessageType<?> typeOf(final Class<?> messageClass) {
    try {
      final var field = messageClass.getDeclaredField("TYPE");
      field.setAccessible(true);
      return (GameMessageType<?>) field.get(null);
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(messageClass + " needs a static TYPE", e);
    }
  }
}
