package org.triplea.sound;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IChannelSubscriber;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.EntityRef;
import games.strategy.net.Messengers;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nullable;

/**
 * A sound channel allowing sounds normally played on the server (for example: in a delegate, such
 * as a the move delegate) to also be played on clients.
 */
public interface ISound extends IChannelSubscriber {
  static void registerHandlers(final Messengers messengers, final GameData gameData) {
    messengers.registerAction(
        PlaySoundForAllMessage.TYPE,
        (final PlaySoundForAllMessage message, final ISound sound) ->
            message.accept(sound, gameData));
    messengers.registerAction(
        PlaySoundToPlayersMessage.TYPE,
        (final PlaySoundToPlayersMessage message, final ISound sound) ->
            message.accept(sound, gameData));
  }

  /**
   * You will want to call this from things that the server only runs (like delegates), and not call
   * this from user interface elements (because all users have these).
   *
   * @param clipName The name of the sound clip to play, found in SoundPath.java
   * @param gamePlayer The player who's sound we want to play (ie: russians infantry might make
   *     different sounds from german infantry, etc). Can be null.
   */
  @RemoteActionCode(0)
  void playSoundForAll(String clipName, GamePlayer gamePlayer);

  class PlaySoundForAllMessage implements GameMessage {
    public static final GameMessageType<PlaySoundForAllMessage> TYPE =
        GameMessageType.of(
            "sound.playSoundForAll", SenderRule.ENGINE, PlaySoundForAllMessage.class);

    private final String clipName;
    @Nullable private final EntityRef gamePlayer;

    public PlaySoundForAllMessage(final String clipName, @Nullable final GamePlayer gamePlayer) {
      this.clipName = clipName;
      this.gamePlayer = gamePlayer == null ? null : EntityRef.of(gamePlayer);
    }

    public void accept(final ISound sound, final GameData gameData) {
      sound.playSoundForAll(
          clipName, gamePlayer == null ? null : gamePlayer.resolvePlayer(gameData));
    }
  }

  /**
   * You will want to call this from things that the server only runs (like delegates), and not call
   * this from user interface elements (because all users have these).
   *
   * @param clipName The name of the sound clip to play, found in SoundPath.java
   * @param playersToSendTo The machines controlling these PlayerId's who we want to hear this
   *     sound.
   * @param butNotThesePlayers The machines controlling these PlayerId's who we do not want to hear
   *     this sound. If the machine controls players in both playersToSendTo and butNotThesePlayers,
   *     they will not hear a sound. (Can be null.)
   * @param includeObservers Whether to include non-playing machines
   */
  @RemoteActionCode(1)
  void playSoundToPlayers(
      String clipName,
      Collection<GamePlayer> playersToSendTo,
      Collection<GamePlayer> butNotThesePlayers,
      boolean includeObservers);

  class PlaySoundToPlayersMessage implements GameMessage {
    public static final GameMessageType<PlaySoundToPlayersMessage> TYPE =
        GameMessageType.of(
            "sound.playSoundToPlayers", SenderRule.ENGINE, PlaySoundToPlayersMessage.class);

    private final String clipName;
    private final List<EntityRef> playersToSendTo;
    @Nullable private final List<EntityRef> butNotThesePlayers;
    private final boolean includeObservers;

    public PlaySoundToPlayersMessage(
        final String clipName,
        final Collection<GamePlayer> playersToSendTo,
        @Nullable final Collection<GamePlayer> butNotThesePlayers,
        final boolean includeObservers) {
      this.clipName = clipName;
      this.playersToSendTo = EntityRef.ofPlayers(playersToSendTo);
      this.butNotThesePlayers = EntityRef.ofPlayers(butNotThesePlayers);
      this.includeObservers = includeObservers;
    }

    public void accept(final ISound sound, final GameData gameData) {
      sound.playSoundToPlayers(
          clipName,
          EntityRef.resolvePlayers(playersToSendTo, gameData),
          EntityRef.resolvePlayers(butNotThesePlayers, gameData),
          includeObservers);
    }
  }
}
