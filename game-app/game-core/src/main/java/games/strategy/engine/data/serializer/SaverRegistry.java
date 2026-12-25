package games.strategy.engine.data.serializer;

import com.google.common.reflect.ClassPath;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;

/**
 * Maps a state/Change/component class to the {@link TextSaver} that serializes it.
 *
 * <p>Savers are discovered <b>additively</b>: on first use the registry scans the class path for
 * {@code *Saver} classes that implement {@link TextSaver} and have a public no-argument
 * constructor, registering each by its {@link TextSaver#type()} and {@link TextSaver#label()}. A
 * new unit therefore only adds its own saver class — no central dispatch file or service index is
 * edited.
 *
 * <p>The scan is broad ({@code games.strategy}) and savers live in the same package as the type
 * they serialize, because many serialized types (e.g. delegate state classes) are package-private
 * and can only be referenced — and their fields accessed — from within their own package. The
 * {@code *Saver} name suffix is a cheap pre-filter so the scan only loads candidate classes.
 */
@Slf4j
public final class SaverRegistry {

  private static final String SCAN_PACKAGE = "games.strategy";
  private static final String SAVER_SUFFIX = "Saver";

  private static final Map<Class<?>, TextSaver<?>> byType = new ConcurrentHashMap<>();
  private static final Map<String, TextSaver<?>> byLabel = new ConcurrentHashMap<>();
  private static volatile boolean scanned = false;

  private SaverRegistry() {}

  private static <T> void register(final TextSaver<T> saver) {
    byType.put(saver.type(), saver);
    final TextSaver<?> other = byLabel.put(saver.label(), saver);
    if (other != null && other.getClass() != saver.getClass()) {
      throw new IllegalStateException(
          "Two savers have the label "
              + saver.label()
              + ": "
              + other.getClass().getName()
              + " and "
              + saver.getClass().getName());
    }
  }

  /** Returns the saver whose {@link TextSaver#label()} is {@code label}, if one is registered. */
  @SuppressWarnings("unchecked")
  static Optional<TextSaver<Object>> forLabel(final String label) {
    ensureScanned();
    return Optional.ofNullable((TextSaver<Object>) byLabel.get(label));
  }

  /** Every registered saver. */
  static Collection<TextSaver<?>> all() {
    ensureScanned();
    return List.copyOf(byLabel.values());
  }

  /** Returns the saver for {@code value}'s exact runtime class, if one is registered. */
  public static Optional<TextSaver<Object>> forInstance(final @Nullable Object value) {
    if (value == null) {
      return Optional.empty();
    }
    ensureScanned();
    @SuppressWarnings("unchecked")
    final TextSaver<Object> saver = (TextSaver<Object>) byType.get(value.getClass());
    return Optional.ofNullable(saver);
  }

  private static void ensureScanned() {
    if (scanned) {
      return;
    }
    synchronized (SaverRegistry.class) {
      if (scanned) {
        return;
      }
      scanClasspath();
      scanned = true;
    }
  }

  private static void scanClasspath() {
    try {
      final ClassPath classPath = ClassPath.from(SaverRegistry.class.getClassLoader());
      for (final ClassPath.ClassInfo info : classPath.getTopLevelClassesRecursive(SCAN_PACKAGE)) {
        if (info.getSimpleName().endsWith(SAVER_SUFFIX)) {
          registerIfSaver(info);
        }
      }
    } catch (final IOException e) {
      log.error("Failed to scan classpath for TextSaver implementations", e);
    }
  }

  private static void registerIfSaver(final ClassPath.ClassInfo info) {
    final Class<?> clazz;
    try {
      clazz = info.load();
    } catch (final LinkageError e) {
      return;
    }
    if (!TextSaver.class.isAssignableFrom(clazz)
        || clazz.isInterface()
        || Modifier.isAbstract(clazz.getModifiers())) {
      return;
    }
    try {
      final TextSaver<?> saver = (TextSaver<?>) clazz.getDeclaredConstructor().newInstance();
      register(saver);
    } catch (final ReflectiveOperationException e) {
      log.warn(
          "TextSaver {} has no usable public no-arg constructor; skipping", clazz.getName(), e);
    }
  }
}
