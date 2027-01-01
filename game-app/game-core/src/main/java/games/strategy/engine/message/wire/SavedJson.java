package games.strategy.engine.message.wire;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.TypeAdapter;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import java.io.IOException;
import lombok.AllArgsConstructor;

/**
 * A part of a message that is written and read like the same part of a save, eg: a change by {@link
 * games.strategy.engine.data.changefactory.ChangeSavers}. In the JSON of the message it is an
 * object like any other, not a text that holds JSON.
 */
@AllArgsConstructor
@JsonAdapter(SavedJson.Adapter.class)
public final class SavedJson {
  private final JsonObject json;

  public JsonObject get() {
    return json;
  }

  static final class Adapter extends TypeAdapter<SavedJson> {
    private static final TypeAdapter<JsonElement> JSON = new Gson().getAdapter(JsonElement.class);

    /** Writes nulls too, which Gson leaves out of messages: savers refuse to do without a field. */
    @Override
    public void write(final JsonWriter out, final SavedJson saved) throws IOException {
      if (saved == null) {
        out.nullValue();
        return;
      }
      final boolean serializeNulls = out.getSerializeNulls();
      out.setSerializeNulls(true);
      JSON.write(out, saved.json);
      out.setSerializeNulls(serializeNulls);
    }

    @Override
    public SavedJson read(final JsonReader in) throws IOException {
      final JsonElement json = JSON.read(in);
      return json.isJsonNull() ? null : new SavedJson(json.getAsJsonObject());
    }
  }
}
