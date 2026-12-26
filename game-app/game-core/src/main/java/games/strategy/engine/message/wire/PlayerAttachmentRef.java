package games.strategy.engine.message.wire;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.IAttachment;

/** Names an attachment of a player, eg: a political action that the player can take. */
public final class PlayerAttachmentRef {
  private final EntityRef player;
  private final String name;

  public PlayerAttachmentRef(final IAttachment attachment) {
    this.player = EntityRef.of((GamePlayer) attachment.getAttachedTo());
    this.name = attachment.getName();
  }

  /**
   * Returns the attachment in the given game.
   *
   * @throws ClassCastException if the player has an attachment of another type with this name.
   */
  public <T extends IAttachment> T resolve(final Class<T> type, final GameData gameData) {
    return type.cast(WireNames.resolve(name, player.resolvePlayer(gameData)::getAttachment));
  }
}
