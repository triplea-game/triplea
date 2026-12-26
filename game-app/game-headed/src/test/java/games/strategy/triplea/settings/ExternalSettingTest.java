package games.strategy.triplea.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;
import org.junit.jupiter.api.Test;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;

final class ExternalSettingTest {
  private final Preferences preferences = new MemoryPreferences();

  @Test
  void keepsTheValueAnEarlierVersionStored() {
    preferences.putInt("SIZE", 18);
    preferences.putBoolean("SHOW", false);

    assertThat(ExternalSetting.ofInt(preferences, "SIZE", 12).getValueOrThrow()).isEqualTo(18);
    assertThat(ExternalSetting.ofBoolean(preferences, "SHOW", true).getValueOrThrow()).isFalse();
  }

  @Test
  void storesAChangeAndTellsListeners() {
    final ExternalSetting<Integer> setting = ExternalSetting.ofInt(preferences, "SIZE", 12);
    final List<Integer> heard = new ArrayList<>();
    setting.addListener(changed -> heard.add(changed.getValueOrThrow()));

    setting.setValue(20);

    assertThat(preferences.getInt("SIZE", 0)).isEqualTo(20);
    assertThat(heard).containsExactly(20);
  }

  @Test
  void clearingGoesBackToTheDefaultAndStoresNothing() {
    preferences.putInt("SIZE", 18);
    final ExternalSetting<Integer> setting = ExternalSetting.ofInt(preferences, "SIZE", 12);

    setting.resetValue();

    assertThat(setting.getValueOrThrow()).isEqualTo(12);
    assertThat(preferences.get("SIZE", null)).isNull();
  }
}
