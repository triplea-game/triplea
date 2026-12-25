package org.triplea.swing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.withSettings;

import java.awt.Component;
import javax.swing.JEditorPane;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockMakers;
import org.mockito.MockedStatic;
import org.triplea.swing.SwingComponents.DialogWithLinksParams;

final class SwingComponentsTest {
  @Test
  void showErrorPutsTheTitleInTheTitleBarAndTheMessageInTheBody() throws Exception {
    assertThat(shownMessage(() -> SwingComponents.showError(null, "Login Failed", "Bad password")))
        .isEqualTo(new Shown("Bad password", "Login Failed", JOptionPane.ERROR_MESSAGE));
  }

  @Test
  void showWarningPutsTheTitleInTheTitleBarAndTheMessageInTheBody() throws Exception {
    assertThat(shownMessage(() -> SwingComponents.showWarning(null, "Title", "Message")))
        .isEqualTo(new Shown("Message", "Title", JOptionPane.WARNING_MESSAGE));
  }

  @Test
  void showDialogPutsTheTitleInTheTitleBarAndTheMessageInTheBody() throws Exception {
    assertThat(shownMessage(() -> SwingComponents.showDialog(null, "Title", "Message")))
        .isEqualTo(new Shown("Message", "Title", JOptionPane.INFORMATION_MESSAGE));
  }

  @Test
  void newMessageDialogPutsTheMessageInTheBody() throws Exception {
    final Component parent = new JPanel();

    assertThat(shownMessage(() -> SwingComponents.newMessageDialog(parent, "Message")).message())
        .isEqualTo("Message");
  }

  @Test
  void showDialogWithLinksShowsTheTextWithItsLink() throws Exception {
    final Shown shown =
        shownMessage(
            () ->
                SwingComponents.showDialogWithLinks(
                    DialogWithLinksParams.builder()
                        .title("Report Uploaded Successfully")
                        .dialogText("<a href='http://example.com'>issue</a>")
                        .build()));

    assertThat(shown.title()).isEqualTo("Report Uploaded Successfully");
    assertThat(shown.message()).isInstanceOf(JPanel.class);
    final Component content = ((JPanel) shown.message()).getComponent(0);
    assertThat(((JEditorPane) content).getText()).contains("http://example.com");
  }

  private record Shown(Object message, String title, int messageType) {}

  /** Returns what {@code action} asks {@link JOptionPane} to show, without opening a dialog. */
  private static Shown shownMessage(final Runnable action) throws Exception {
    final Shown[] shown = new Shown[1];
    // static mocks are per thread, and the dialogs open on the event dispatch thread
    final MockedStatic<?>[] optionPane = new MockedStatic<?>[1];
    SwingUtilities.invokeAndWait(
        () ->
            optionPane[0] =
                mockStatic(JOptionPane.class, withSettings().mockMaker(MockMakers.INLINE)));
    action.run();
    SwingUtilities.invokeAndWait(
        () -> {
          final ArgumentCaptor<Object> message = ArgumentCaptor.forClass(Object.class);
          final ArgumentCaptor<String> title = ArgumentCaptor.forClass(String.class);
          final ArgumentCaptor<Integer> type = ArgumentCaptor.forClass(Integer.class);
          try (MockedStatic<?> mock = optionPane[0]) {
            mock.verify(
                () ->
                    JOptionPane.showMessageDialog(
                        any(), message.capture(), title.capture(), type.capture()));
          }
          shown[0] = new Shown(message.getValue(), title.getValue(), type.getValue());
        });
    return shown[0];
  }
}
