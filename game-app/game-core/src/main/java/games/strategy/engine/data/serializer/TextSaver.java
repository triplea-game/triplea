package games.strategy.engine.data.serializer;

import com.google.gson.JsonObject;

/**
 * An explicit text (JSON) serializer for a single type {@code T}, used by the text save format to
 * replace Java serialization. Each implementation owns exactly one type and defines an explicit
 * contract for its persisted state, independent of the type's Java field layout.
 *
 * <p>{@link SaverRegistry} finds implementations by scanning the class path: a new saver is a class
 * whose name ends in {@code Saver}, next to the type it saves, with a public no-argument
 * constructor.
 *
 * <p>References to other game entities must be written and read through {@link GameRefResolver} (by
 * name for static entities, by UUID for {@code Unit}), never by embedding the referenced entity's
 * own state.
 *
 * @param <T> the type this saver handles.
 */
public interface TextSaver<T> {

  /** The exact runtime type this saver handles; used as the registry key. */
  Class<T> type();

  /**
   * The name that stands for {@link #type()} in a save. It must never change once released, so
   * override this with the old name when renaming the class.
   */
  default String label() {
    return type().getSimpleName();
  }

  /** Writes the persisted state of {@code value} to a fresh JSON object. */
  JsonObject write(T value, GameRefResolver refs);

  /**
   * Reconstructs a {@code T} from JSON produced by {@link #write}, possibly in another version.
   * {@link SaverSupport#readNested} adds the fields that the save lacks, with the values they have
   * in a new {@code T}, so implementations need not handle missing fields. Give a new field the
   * initial value that older saves should get: the delegate that takes the state over may start
   * with another one. A field without a {@link #hasDefault default} is required. {@code T} needs a
   * no-argument constructor, of any visibility. Ignore unknown fields.
   */
  T read(JsonObject json, GameRefResolver refs);

  /**
   * Whether a save that lacks {@code field} is read with the value from a new {@code T}. Return
   * false for a field whose loss would change the game unnoticed. {@link #read} then finds it
   * missing and has to fail.
   */
  default boolean hasDefault(final String field) {
    return true;
  }
}
