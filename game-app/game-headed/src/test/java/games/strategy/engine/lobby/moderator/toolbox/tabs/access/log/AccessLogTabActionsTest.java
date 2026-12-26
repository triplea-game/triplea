package games.strategy.engine.lobby.moderator.toolbox.tabs.access.log;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import games.strategy.engine.lobby.client.ui.action.ActionDuration;
import games.strategy.engine.lobby.client.ui.action.ActionDurationDialog;
import games.strategy.engine.lobby.moderator.toolbox.MessagePopup;
import java.util.Optional;
import javax.swing.table.DefaultTableModel;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;
import org.mockito.MockedStatic;
import org.triplea.http.client.lobby.moderator.toolbox.banned.user.UserBanParams;
import org.triplea.swing.SwingComponents;

class AccessLogTabActionsTest {

  @Test
  void banUserBansTheClickedPlayerWhenTheRowsChangeWhileTheDialogIsOpen() {
    final AccessLogTabModel accessLogTabModel = mock(AccessLogTabModel.class);
    final DefaultTableModel tableModel =
        new DefaultTableModel(
            new String[][] {{"date", "clicked", "1.1.1.1", "clicked-id"}},
            new String[] {"Access Date", "Username", "IP", "System Id"});
    final ActionDuration duration =
        mock(ActionDuration.class, withSettings().mockMaker(MockMakers.INLINE));
    when(duration.toMinutes()).thenReturn(15L);

    try (MockedStatic<ActionDurationDialog> durationDialog =
            mockStatic(ActionDurationDialog.class, withSettings().mockMaker(MockMakers.INLINE));
        MockedStatic<SwingComponents> swingComponents =
            mockStatic(SwingComponents.class, withSettings().mockMaker(MockMakers.INLINE));
        MockedStatic<MessagePopup> ignored =
            mockStatic(MessagePopup.class, withSettings().mockMaker(MockMakers.INLINE))) {
      final ActionDurationDialog dialog =
          mock(ActionDurationDialog.class, withSettings().mockMaker(MockMakers.INLINE));
      final var dialogBuilder =
          mock(ActionDurationDialog.ActionDurationDialogBuilder.class, RETURNS_SELF);
      when(dialogBuilder.build()).thenReturn(dialog);
      durationDialog.when(ActionDurationDialog::builder).thenReturn(dialogBuilder);
      when(dialog.prompt())
          .thenAnswer(
              invocation -> {
                tableModel.setRowCount(0);
                tableModel.addRow(new String[] {"date", "other", "2.2.2.2", "other-id"});
                return Optional.of(duration);
              });
      swingComponents
          .when(() -> SwingComponents.promptUser(any(), any(), any()))
          .thenAnswer(
              invocation -> {
                invocation.getArgument(2, Runnable.class).run();
                return null;
              });

      new AccessLogTabActions(null, accessLogTabModel).banUser().accept(0, tableModel);
    }

    verify(accessLogTabModel)
        .banUser(
            UserBanParams.builder()
                .username("clicked")
                .ip("1.1.1.1")
                .systemId("clicked-id")
                .minutesToBan(15)
                .build());
  }
}
