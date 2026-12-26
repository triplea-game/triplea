package games.strategy.engine.history;

import java.io.Serializable;

/**
 * An object that is able to write a history node to a {@link HistoryWriter} for persistent storage.
 */
public sealed interface SerializationWriter extends Serializable
    permits ChangeSerializationWriter,
        EventChildWriter,
        EventHistorySerializer,
        RoundHistorySerializer,
        StepHistorySerializer {
  void write(HistoryWriter writer);
}
