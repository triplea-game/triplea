package games.strategy.engine.message.json;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.collect.ImmutableBiMap;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import games.strategy.engine.framework.startup.mc.messages.ModeratorMessage;
import games.strategy.net.INode;
import java.io.IOException;
import java.io.Serializable;
import java.io.StringReader;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

/**
 * Writes and reads frames as JSON: an object with the label of the frame and its content, eg:
 * {@code {"hasEndPointImplementor": {"endPointName": "chat"}}}. Like those of messages, labels are
 * fixed names, so that a class can be renamed.
 */
@Slf4j
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class MessageFrames {
  /**
   * Goes up when older releases can't cope with the messages any more. Their players then read that
   * they must update. Releases that sent no JSON over a relay count as 0.
   */
  public static final int VERSION = 2;

  /**
   * The largest frames carry a whole game, as Base64. A message to a relay can be 16 MiB, so this
   * leaves room for what is put around the frame.
   */
  public static final int MAX_LENGTH = 15 * 1024 * 1024;

  @VisibleForTesting
  public static final ImmutableBiMap<String, Class<? extends Serializable>> TYPES_BY_LABEL =
      ImmutableBiMap.<String, Class<? extends Serializable>>builder()
          .put("hubInvoke", HubInvoke.class)
          .put("spokeInvoke", SpokeInvoke.class)
          .put("hubInvocationResults", HubInvocationResults.class)
          .put("spokeInvocationResults", SpokeInvocationResults.class)
          .put("hasEndPointImplementor", HasEndPointImplementor.class)
          .put("noLongerHasEndPointImplementor", NoLongerHasEndPointImplementor.class)
          .put("moderatorMessage", ModeratorMessage.class)
          .build();

  // A '<' would take six characters rather than one, and more with each envelope around the frame
  private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

  /**
   * Writes a frame.
   *
   * @throws IllegalArgumentException If it is too long for its receiver.
   */
  public static String toJson(final Serializable frame) {
    final String label = TYPES_BY_LABEL.inverse().get(frame.getClass());
    if (label == null) {
      throw new IllegalArgumentException("Frame without a label: " + frame.getClass());
    }
    final String json = GSON.toJson(Map.of(label, frame));
    if (json.length() > MAX_LENGTH) {
      throw new IllegalArgumentException("Too long to send: " + label + " " + json.length());
    }
    return json;
  }

  /** Returns nothing, and logs why, if another node sent something that is no frame. */
  public static Optional<Serializable> read(final @Nullable String json, final INode sender) {
    try {
      return Optional.of(parse(json));
    } catch (final IOException | RuntimeException e) {
      // Not a warning, which would show a dialog to the player
      log.info("Refused what {} sent: {}", sender, StringUtils.truncate(e.toString(), 500));
      return Optional.empty();
    }
  }

  private static Serializable parse(final @Nullable String json) throws IOException {
    if (json == null || json.length() > MAX_LENGTH) {
      throw new IOException(json == null ? "Nothing" : "Too long: " + json.length());
    }
    final JsonReader reader = new JsonReader(new StringReader(json));
    reader.beginObject();
    final String label = reader.nextName();
    final Class<? extends Serializable> type = TYPES_BY_LABEL.get(label);
    if (type == null) {
      throw new IOException("Unknown label: " + label);
    }
    final Serializable frame = GSON.getAdapter(type).read(reader);
    reader.endObject();
    if (frame == null || reader.peek() != JsonToken.END_DOCUMENT) {
      throw new IOException("More or less than one frame: " + label);
    }
    return frame;
  }
}
