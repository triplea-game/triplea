package games.strategy.engine.message.wire;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.IAttachment;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.SenderRule;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

/** Reply that names attachments of players, eg: the actions that a player can choose. */
public class AttachmentsResponse implements GameMessage {
  public static final GameMessageType<AttachmentsResponse> TYPE =
      GameMessageType.of("reply.attachmentsResponse", SenderRule.REPLY, AttachmentsResponse.class);

  private final List<PlayerAttachmentRef> attachments;

  public AttachmentsResponse(final Collection<? extends IAttachment> attachments) {
    this.attachments = attachments.stream().map(PlayerAttachmentRef::new).toList();
  }

  /** Returns a list that can be changed. */
  public <T extends IAttachment> List<T> resolve(final Class<T> type, final GameData gameData) {
    return attachments.stream()
        .map(attachment -> attachment.resolve(type, gameData))
        .collect(Collectors.toList());
  }
}
