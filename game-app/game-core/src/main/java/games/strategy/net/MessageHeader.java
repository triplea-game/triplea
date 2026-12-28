package games.strategy.net;

import java.io.Serializable;
import javax.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * The envelope for a message consisting of both the header and payload. The header specifies the
 * source and destination nodes of the message.
 */
@Getter
@AllArgsConstructor
public class MessageHeader implements Serializable {
  private static final long serialVersionUID = -2854966142411168305L;
  // to is null for a message to everyone, which only a relay delivers
  @Nullable private final INode to;
  // from can be null if the sending node doesnt know its own address
  @Nullable private final INode from;
  private final Serializable message;

  public boolean isAddressedTo(INode target) {
    return target.equals(to);
  }
}
