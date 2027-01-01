package games.strategy.engine.message.wire;

import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import java.io.IOException;
import java.util.Base64;

/** Writes the bytes of a field as one text. By default, Gson writes an array of numbers. */
public final class Base64Bytes extends TypeAdapter<byte[]> {
  /** Gson calls this only for a field that is not null, see {@code JsonAdapter#nullSafe}. */
  @Override
  public void write(final JsonWriter out, final byte[] bytes) throws IOException {
    out.value(Base64.getEncoder().encodeToString(bytes));
  }

  @Override
  public byte[] read(final JsonReader in) throws IOException {
    return Base64.getDecoder().decode(in.nextString());
  }
}
