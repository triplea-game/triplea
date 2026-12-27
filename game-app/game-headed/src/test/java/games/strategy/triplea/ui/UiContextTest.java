package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.framework.LocalPlayers;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;

/** Unit tests for the map skin preference written from the View menu. */
final class UiContextTest {
  private static final String MAP_SKIN = "MapSkin";

  @Test
  void shouldUseActiveSkinOrMapForScalePreferences() throws BackingStoreException {
    final String mapName = "map-" + UUID.randomUUID();
    final String skinName = "skin-" + UUID.randomUUID();
    final Preferences root = Preferences.userNodeForPackage(UiContext.class);
    final Preferences map = root.node(mapName);
    final Preferences skin = root.node(skinName);
    try {
      assertThat(UiContext.scalePreferences(mapName, null)).isEqualTo(map);
      final Preferences selected = UiContext.scalePreferences(mapName, skinName);
      assertThat(selected).isEqualTo(skin);
      selected.putDouble("MapScale", 1.5);
      assertThat(UiContext.scalePreferences(mapName, skinName).getDouble("MapScale", 1.0))
          .isEqualTo(1.5);
    } finally {
      skin.removeNode();
      map.removeNode();
    }
  }

  @Test
  @DisplayName("A chosen skin name is stored under MapSkin")
  void shouldStoreSkinName() {
    final Preferences prefs = new MemoryPreferences();

    UiContext.setMapSkinPreference(prefs, "NATO");

    assertThat(prefs.get(MAP_SKIN, null))
        .as("empty preferences should remember the selected skin")
        .isEqualTo("NATO");
  }

  @Test
  @DisplayName("Original removes a previously stored map skin")
  void shouldRemoveSkinWhenOriginalIsSelected() {
    final Preferences prefs = new MemoryPreferences();
    prefs.put(MAP_SKIN, "NATO");

    UiContext.setMapSkinPreference(prefs, "Original");

    assertOriginalSkinIsNotStored(prefs);
  }

  @Test
  @DisplayName("A new skin name replaces the previously stored skin")
  void shouldReplaceStoredSkin() {
    final Preferences prefs = new MemoryPreferences();
    prefs.put(MAP_SKIN, "NATO");

    UiContext.setMapSkinPreference(prefs, "Winter");

    assertThat(prefs.get(MAP_SKIN, null))
        .as("selecting another skin replaces the saved name")
        .isEqualTo("Winter");
  }

  @Test
  @DisplayName("A skin that fails to load puts the stored skin back")
  void shouldRestoreStoredSkinWhenBuildFails() {
    final Preferences prefs = new MemoryPreferences();
    prefs.put(MAP_SKIN, "NATO");

    assertThatThrownBy(() -> UiContext.withMapSkinPreference(prefs, "Broken", failingBuild()))
        .isInstanceOf(IllegalStateException.class);

    assertThat(prefs.get(MAP_SKIN, null))
        .as("the skin saved before the failed change stays selected")
        .isEqualTo("NATO");
  }

  @Test
  @DisplayName("A skin that fails to load leaves MapSkin absent when nothing was stored")
  void shouldClearSkinWhenBuildFailsAndNothingWasStored() {
    final Preferences prefs = new MemoryPreferences();

    assertThatThrownBy(() -> UiContext.withMapSkinPreference(prefs, "Broken", failingBuild()))
        .isInstanceOf(IllegalStateException.class);

    assertThat(prefs.get(MAP_SKIN, null)).as("the failed skin is not kept").isNull();
  }

  private static Supplier<UiContext> failingBuild() {
    return () -> {
      throw new IllegalStateException("skin failed verification");
    };
  }

  @Test
  @DisplayName("Original leaves MapSkin absent when nothing was stored")
  void shouldLeaveSkinAbsentWhenOriginalIsSelected() {
    final Preferences prefs = new MemoryPreferences();

    UiContext.setMapSkinPreference(prefs, "Original");

    assertOriginalSkinIsNotStored(prefs);
  }

  @Test
  @DisplayName("A new skin context keeps the local players for the next turn change")
  void shouldInheritLocalPlayers() {
    final GamePlayer remotePlayer = mock(GamePlayer.class);
    final LocalPlayers localPlayers = mock(LocalPlayers.class);
    when(localPlayers.playing(remotePlayer)).thenReturn(false);
    final UiContext previous = mock(UiContext.class);
    when(previous.getLocalPlayers()).thenReturn(localPlayers);
    final UiContext skinned = mock(UiContext.class, CALLS_REAL_METHODS);

    skinned.inheritPlayers(previous);

    assertThat(skinned.getLocalPlayers()).isSameAs(localPlayers);
    assertThat(skinned.setCurrentPlayer(remotePlayer)).isTrue();
    assertThat(skinned.isCurrentPlayerRemote()).isTrue();
  }

  @Test
  @DisplayName("A new skin context keeps the current player")
  void shouldInheritCurrentPlayer() {
    final GamePlayer localPlayer = mock(GamePlayer.class);
    final LocalPlayers localPlayers = mock(LocalPlayers.class);
    when(localPlayers.playing(localPlayer)).thenReturn(true);
    final UiContext previous = mock(UiContext.class);
    when(previous.getLocalPlayers()).thenReturn(localPlayers);
    when(previous.getCurrentPlayer()).thenReturn(localPlayer);
    final UiContext skinned = mock(UiContext.class, CALLS_REAL_METHODS);

    skinned.inheritPlayers(previous);

    assertThat(skinned.getCurrentPlayer()).isSameAs(localPlayer);
    assertThat(skinned.isCurrentPlayerRemote()).isFalse();
  }

  @Test
  @DisplayName("A new skin context keeps what the player chose to show on the map")
  void shouldInheritDisplayOptions() {
    final UiContext previous = mock(UiContext.class, CALLS_REAL_METHODS);
    previous.setShowUnits(false);
    previous.setShowTerritoryEffects(true);
    previous.setShowUnitsInStatusBar(false);
    final UiContext skinned = mock(UiContext.class, CALLS_REAL_METHODS);
    skinned.setShowUnits(true);
    skinned.setShowTerritoryEffects(false);
    skinned.setShowUnitsInStatusBar(true);

    skinned.inheritDisplayOptions(previous);

    assertThat(skinned.getShowUnits()).isFalse();
    assertThat(skinned.getShowTerritoryEffects()).isTrue();
    assertThat(skinned.isShowUnitsInStatusBar()).isFalse();
  }

  @Test
  @DisplayName("Original is the current skin when no skin is stored")
  void shouldMarkOriginalCurrentWhenNoSkinIsStored() {
    final UiContext noStoredSkin = mock(UiContext.class, CALLS_REAL_METHODS);

    assertThat(noStoredSkin.new MapSkin("Original").isCurrentSkin()).isTrue();
    assertThat(noStoredSkin.new MapSkin("NATO").isCurrentSkin()).isFalse();
  }

  private static void assertOriginalSkinIsNotStored(final Preferences prefs) {
    assertThat(prefs.get(MAP_SKIN, null))
        .as("Original clears MapSkin so the map art is used")
        .isNull();
  }
}
