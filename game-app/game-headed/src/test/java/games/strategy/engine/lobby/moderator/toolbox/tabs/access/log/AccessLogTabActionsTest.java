package games.strategy.engine.lobby.moderator.toolbox.tabs.access.log;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import games.strategy.engine.lobby.client.ui.action.RecordInfractionAction;
import java.util.function.UnaryOperator;
import javax.swing.table.DefaultTableModel;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockMakers;
import org.mockito.MockedStatic;
import org.triplea.http.client.lobby.moderator.RecordInfractionRequest;
import org.triplea.http.client.lobby.moderator.RecordInfractionRequest.RecordInfractionRequestBuilder;

class AccessLogTabActionsTest {

  @Test
  void infractionIsAboutTheClickedPlayerWhenTheRowsChangeWhileTheDialogIsOpen() {
    final DefaultTableModel tableModel =
        new DefaultTableModel(
            new String[][] {{"date", "clicked", "1.1.1.1", "clicked-id"}},
            new String[] {"Access Date", "Username", "IP", "System Id"});
    final var actionBuilder =
        mock(RecordInfractionAction.RecordInfractionActionBuilder.class, RETURNS_SELF);
    when(actionBuilder.build()).thenReturn(mock(RecordInfractionAction.class));

    try (MockedStatic<RecordInfractionAction> action =
        mockStatic(RecordInfractionAction.class, withSettings().mockMaker(MockMakers.INLINE))) {
      action.when(RecordInfractionAction::builder).thenReturn(actionBuilder);
      new AccessLogTabActions(null, mock(AccessLogTabModel.class))
          .recordInfraction()
          .accept(0, tableModel);
    }
    tableModel.setRowCount(0);
    tableModel.addRow(new String[] {"date", "other", "2.2.2.2", "other-id"});

    @SuppressWarnings("unchecked")
    final ArgumentCaptor<UnaryOperator<RecordInfractionRequestBuilder>> playerIdentifier =
        ArgumentCaptor.forClass(UnaryOperator.class);
    verify(actionBuilder).playerIdentifier(playerIdentifier.capture());
    verify(actionBuilder).playerLookup(any());
    assertThat(playerIdentifier.getValue().apply(RecordInfractionRequest.builder()).build())
        .isEqualTo(
            RecordInfractionRequest.builder()
                .username("clicked")
                .ip("1.1.1.1")
                .systemId("clicked-id")
                .build());
  }
}
