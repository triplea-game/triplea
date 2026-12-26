package org.triplea.sound;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.framework.AbstractGame;
import games.strategy.net.Messengers;
import java.util.Collection;
import lombok.AllArgsConstructor;

/** Sends what every node of the game plays as messages. */
@AllArgsConstructor
public class SoundMessages implements ISound {
  private final Messengers messengers;

  @Override
  public void playSoundForAll(final String clipName, final GamePlayer gamePlayer) {
    messengers.sendChannelMessage(
        AbstractGame.getSoundChannel(), new PlaySoundForAllMessage(clipName, gamePlayer));
  }

  @Override
  public void playSoundToPlayers(
      final String clipName,
      final Collection<GamePlayer> playersToSendTo,
      final Collection<GamePlayer> butNotThesePlayers,
      final boolean includeObservers) {
    messengers.sendChannelMessage(
        AbstractGame.getSoundChannel(),
        new PlaySoundToPlayersMessage(
            clipName, playersToSendTo, butNotThesePlayers, includeObservers));
  }
}
