package games.strategy.engine.framework.startup.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.framework.startup.mc.ClientModel;
import games.strategy.engine.framework.startup.mc.IRemoteModelListener;
import games.strategy.net.IClientMessenger;
import games.strategy.net.Node;
import java.awt.Container;
import java.net.InetSocketAddress;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

final class ClientSetupPanelTest {
  private final ClientModel clientModel = mock(ClientModel.class);

  @BeforeEach
  void setUp() {
    final IClientMessenger messenger = mock(IClientMessenger.class);
    when(messenger.getLocalNode())
        .thenReturn(new Node("me", new InetSocketAddress("127.0.0.1", 3300)));
    when(clientModel.getClientMessenger()).thenReturn(messenger);
    final Map<String, Collection<String>> alliances = new LinkedHashMap<>();
    alliances.put("Germans", List.of("Axis"));
    alliances.put("Japanese", List.of("Axis"));
    alliances.put("Italians", List.of("Axis"));
    alliances.put("Russians", List.of("Allies"));
    when(clientModel.getPlayerNamesAndAlliancesInTurnOrder()).thenReturn(alliances);
    when(clientModel.getPlayersEnabledListing())
        .thenReturn(Map.of("Germans", true, "Japanese", true, "Italians", true, "Russians", true));
  }

  @Test
  void clickingAnAllianceReleasesTheSidesThisPlayerHolds() throws Exception {
    when(clientModel.getPlayerToNodesMapping())
        .thenReturn(
            Map.of("Germans", "me", "Japanese", "me", "Italians", "other", "Russians", "me"));

    clickAlliance("[Axis]");

    verify(clientModel).releasePlayer("Germans");
    verify(clientModel).releasePlayer("Japanese");
    verify(clientModel, never()).releasePlayer("Italians");
    verify(clientModel, never()).releasePlayer("Russians");
    verify(clientModel, never()).takePlayer(any());
  }

  @Test
  void clickingAnAllianceTakesTheSidesNobodyHolds() throws Exception {
    when(clientModel.getPlayerToNodesMapping()).thenReturn(Map.of("Italians", "other"));

    clickAlliance("[Axis]");

    verify(clientModel).takePlayer("Germans");
    verify(clientModel).takePlayer("Japanese");
    verify(clientModel, never()).takePlayer("Italians");
    verify(clientModel, never()).takePlayer("Russians");
    verify(clientModel, never()).releasePlayer(any());
  }

  @Test
  void downloadIsOfferedOnlyWhileTheMapIsMissing() throws Exception {
    when(clientModel.getMissingMap()).thenReturn(Optional.of("Some Map"), Optional.empty());

    final ClientSetupPanel panel = new ClientSetupPanel(clientModel);
    assertThat(buttons(panel)).extracting(JButton::getText).contains("Download Map");

    final ArgumentCaptor<IRemoteModelListener> listener =
        ArgumentCaptor.forClass(IRemoteModelListener.class);
    verify(clientModel).setRemoteModelListener(listener.capture());
    listener.getValue().playerListChanged();
    SwingUtilities.invokeAndWait(
        () ->
            assertThat(buttons(panel)).extracting(JButton::getText).doesNotContain("Download Map"));
  }

  /** Shows the panel for the sides set up in the model, then clicks the first such alliance. */
  private void clickAlliance(final String alliance) throws Exception {
    final ClientSetupPanel panel = new ClientSetupPanel(clientModel);
    final ArgumentCaptor<IRemoteModelListener> listener =
        ArgumentCaptor.forClass(IRemoteModelListener.class);
    verify(clientModel).setRemoteModelListener(listener.capture());
    listener.getValue().playerListChanged();
    SwingUtilities.invokeAndWait(
        () ->
            buttons(panel)
                .filter(button -> button.getText().equals(alliance))
                .findFirst()
                .orElseThrow()
                .doClick());
  }

  private static Stream<JButton> buttons(final Container container) {
    return Stream.of(container.getComponents())
        .flatMap(
            component ->
                component instanceof JButton button
                    ? Stream.of(button)
                    : component instanceof Container child ? buttons(child) : Stream.empty());
  }
}
