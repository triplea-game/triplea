package org.triplea.sound;

import games.strategy.engine.framework.I18n;
import games.strategy.triplea.settings.BooleanClientSettingPersistence;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.settings.ExternalSetting;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import javax.swing.JMenuItem;
import org.triplea.swing.JMenuItemCheckBoxBuilder;
import org.triplea.swing.key.binding.KeyCode;

/** The player's choice of sounds. */
public final class SoundOptions {
  private static final Map<String, ExternalSetting<Boolean>> settingsByClip =
      new ConcurrentHashMap<>();

  private SoundOptions() {}

  /** Whether a clip plays; there is one setting per clip, whoever asks. */
  public static ExternalSetting<Boolean> forClip(final String clipName) {
    return settingsByClip.computeIfAbsent(
        clipName,
        clip ->
            new ExternalSetting<>(
                () -> !ClipPlayer.isSoundClipMuted(clip),
                on -> ClipPlayer.setSoundClipMute(clip, !on),
                true));
  }

  /** The settings of all clips but the chat's, which have their own page, sorted by title. */
  public static Map<String, ExternalSetting<Boolean>> getGameSoundsByTitle() {
    return SoundPath.getAllSoundOptionsWithDescription().entrySet().stream()
        .filter(entry -> !entry.getKey().startsWith("chat_"))
        .collect(
            Collectors.toMap(
                entry -> I18n.text(entry.getValue()),
                entry -> forClip(entry.getKey()),
                (a, b) -> a,
                TreeMap::new));
  }

  /** Builds a checkbox menu item to turn sounds on or off. */
  public static JMenuItem buildGlobalSoundSwitchMenuItem() {
    final JMenuItem enableSoundMenuItem =
        new JMenuItemCheckBoxBuilder(I18n.text("calc.SoundOptions.enableSound"), KeyCode.N)
            .bindSetting(new BooleanClientSettingPersistence(ClientSetting.soundEnabled))
            .build();

    if (!ClipPlayer.hasAudio()) {
      enableSoundMenuItem.setEnabled(false);
      enableSoundMenuItem.setToolTipText(I18n.text("calc.SoundOptions.noAudioDevice"));
    }
    return enableSoundMenuItem;
  }
}
