package games.strategy.engine.message;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.triplea.http.client.web.socket.messages.MessageType;

class WireMessageLabelsTest {
  private final List<GameMessageType<?>> messageTypes = WireMessageTypes.findAll();

  @Test
  void labelsAreUnique() {
    assertThat(messageTypes).isNotEmpty();
    assertThat(labels()).doesNotHaveDuplicates();
  }

  @Test
  void labelsAreShortFixedNamesRatherThanClassNames() {
    assertThat(labels()).allMatch(label -> label.matches("[a-zA-Z]+\\.[a-zA-Z]+"));
  }

  @Test
  void everyTypeNamesItsOwnClass() {
    assertThat(messageTypes.stream().map(MessageType::getPayloadType).collect(Collectors.toList()))
        .as("a TYPE copied from another message still names that message's class")
        .doesNotHaveDuplicates();
  }

  private List<String> labels() {
    return messageTypes.stream().map(MessageType::getMessageTypeId).collect(Collectors.toList());
  }
}
