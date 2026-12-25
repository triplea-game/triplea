package games.strategy.triplea.settings;

import java.util.Collection;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import javax.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;

/**
 * A setting that is stored outside {@link ClientSetting}, under the class that uses it. It lets the
 * settings window edit such a value where it already is, so players keep what they have chosen.
 *
 * <p>As with {@link ClientSetting}, a changed value needs a {@link #flush()} to reach the disk at
 * once.
 */
@Slf4j
public final class ExternalSetting<T> implements GameSetting<T> {
  private final Supplier<T> reader;
  private final Consumer<T> writer;
  private final T defaultValue;
  private final Collection<Consumer<GameSetting<T>>> listeners = new CopyOnWriteArrayList<>();
  // map drawing reads some of these for every unit, and on Windows each preferences read goes to
  // the registry
  private volatile @Nullable T cachedValue;

  public ExternalSetting(final Supplier<T> reader, final Consumer<T> writer, final T defaultValue) {
    this.reader = reader;
    this.writer = writer;
    this.defaultValue = defaultValue;
  }

  public static ExternalSetting<Boolean> ofBoolean(
      final Class<?> owner, final String key, final boolean defaultValue) {
    return ofBoolean(Preferences.userNodeForPackage(owner), key, defaultValue);
  }

  static ExternalSetting<Boolean> ofBoolean(
      final Preferences preferences, final String key, final boolean defaultValue) {
    return new ExternalSetting<>(
        () -> preferences.getBoolean(key, defaultValue),
        value -> store(preferences, key, value, defaultValue),
        defaultValue);
  }

  public static ExternalSetting<Integer> ofInt(
      final Class<?> owner, final String key, final int defaultValue) {
    return ofInt(Preferences.userNodeForPackage(owner), key, defaultValue);
  }

  static ExternalSetting<Integer> ofInt(
      final Preferences preferences, final String key, final int defaultValue) {
    return new ExternalSetting<>(
        () -> preferences.getInt(key, defaultValue),
        value -> store(preferences, key, value, defaultValue),
        defaultValue);
  }

  private static <T> void store(
      final Preferences preferences, final String key, final T value, final T defaultValue) {
    if (value.equals(defaultValue)) {
      preferences.remove(key);
    } else {
      preferences.put(key, value.toString());
    }
  }

  /** Writes the changed settings of all owners to disk, which can be slow. */
  static void flush() {
    try {
      Preferences.userRoot().flush();
    } catch (final BackingStoreException e) {
      log.warn("Failed to persist settings", e);
    }
  }

  @Override
  public boolean isSet() {
    return true;
  }

  @Override
  public void setValue(final @Nullable T value) {
    final T newValue = value == null ? defaultValue : value;
    writer.accept(newValue);
    cachedValue = newValue;
    listeners.forEach(listener -> listener.accept(this));
  }

  @Override
  public Optional<T> getDefaultValue() {
    return Optional.of(defaultValue);
  }

  @Override
  public Optional<T> getValue() {
    final T cached = cachedValue;
    if (cached != null) {
      return Optional.of(cached);
    }
    final T value = reader.get();
    cachedValue = value;
    return Optional.of(value);
  }

  @Override
  public void resetValue() {
    setValue(null);
  }

  @Override
  public void addListener(final Consumer<GameSetting<T>> listener) {
    listeners.add(listener);
  }

  @Override
  public void removeListener(final Consumer<GameSetting<T>> listener) {
    listeners.remove(listener);
  }
}
