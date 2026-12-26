package org.triplea.debug;

import com.google.common.base.Preconditions;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.lookandfeel.LookAndFeelSwingFrameListener;
import games.strategy.triplea.EngineImageLoader;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.net.URI;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import org.triplea.debug.error.reporting.UploadDecisionModule;
import org.triplea.http.client.error.report.ErrorReportClient;
import org.triplea.swing.JButtonBuilder;
import org.triplea.swing.JEditorPaneWithClickableLinks;
import org.triplea.swing.JFrameBuilder;
import org.triplea.swing.SwingComponents;
import org.triplea.swing.jpanel.JPanelBuilder;

/**
 * Class for showing a modal error dialog to the user. The dialog has an 'ok' button to close it and
 * an 'upload and report' button if it greater than 'warning' to upload an error report.
 *
 * <p>Note on threading: If we get an error while EDT thread is lock, we will not be able to create
 * a new window. If we do it tries to grab an EDT lock, and we get into a deadlock situation. To
 * avoid this we create the error message window early and then show/hide it as needed.
 *
 * <p>Async behavior note: once the window is displayed, further error messages are ignored.
 */
public enum ErrorMessage {
  INSTANCE;

  private final JFrame windowReference;
  private final JEditorPaneWithClickableLinks errorMessagePane =
      new JEditorPaneWithClickableLinks("");
  private final AtomicBoolean isVisible = new AtomicBoolean(false);
  private volatile boolean enableErrorPopup = false;

  private final JButton okButton = new JButtonBuilder().okTitle().selected(true).build();
  private final JButton uploadButton = new JButton();

  ErrorMessage() {
    errorMessagePane.setBorder(new EmptyBorder(5, 20, 5, 10));
    windowReference =
        new JFrameBuilder()
            .iconImage(EngineImageLoader.loadFrameIcon())
            .alwaysOnTop()
            .minSize(350, 150)
            .windowClosedAction(this::hide)
            .add(
                new JPanelBuilder()
                    .border(10)
                    .borderLayout()
                    .addCenter(SwingComponents.newJScrollPane(errorMessagePane))
                    .addSouth(
                        new JPanelBuilder()
                            .border(20, 0, 0, 0)
                            .boxLayoutHorizontal()
                            .addHorizontalGlue()
                            .add(okButton)
                            .addHorizontalStrut(5)
                            .add(uploadButton)
                            .addHorizontalGlue()
                            .build())
                    .build())
            .build();
    okButton.addActionListener(e -> hide());
    windowReference.setModalExclusionType(Dialog.ModalExclusionType.APPLICATION_EXCLUDE);
    LookAndFeelSwingFrameListener.register(windowReference);
  }

  /**
   * Set this to true on non-headless environments to actively notify user of errors via a pop-up
   * message.
   */
  public static void initialize() {
    Preconditions.checkState(
        !GraphicsEnvironment.isHeadless(),
        "Error, must not enable error pop-up in a headless environment, there will "
            + "be errors rendering swing components. Check the call flow to this point and make "
            + "sure we do not enable error reporting unless we are in a non-headless environment");
    INSTANCE.enableErrorPopup = true;
  }

  /**
   * Updates the text of the error message dialog and sets the error message dialog to visible.
   * Note, we hide and reveal the error message dialog instead of creating and disposing it to avoid
   * swing component creation threading issues.
   */
  public static void show(final LoggerRecord loggerRecord) {
    if (INSTANCE.enableErrorPopup && INSTANCE.isVisible.compareAndSet(false, true)) {
      INSTANCE.setUploadRecord(loggerRecord);

      SwingUtilities.invokeLater(
          () -> {
            INSTANCE.setTexts();
            INSTANCE.errorMessagePane.setText(new ErrorMessageFormatter().apply(loggerRecord));
            INSTANCE.windowReference.pack();
            INSTANCE.windowReference.setLocationRelativeTo(null);
            INSTANCE.windowReference.setVisible(true);
          });
    }
  }

  /** Sets the texts when the window is shown, as it can be created before the language is set. */
  private void setTexts() {
    windowReference.setTitle(I18n.text("common.error"));
    okButton.setText(UIManager.getString("OptionPane.okButtonText"));
    uploadButton.setText(I18n.text("lobby.ErrorMessage.report"));
    uploadButton.setToolTipText(I18n.text("lobby.ErrorMessage.report.tooltip"));
  }

  private void setUploadRecord(final LoggerRecord logRecord) {
    activateUploadErrorReportButton(ClientSetting.lobbyUri.getValueOrThrow(), logRecord);
  }

  private void activateUploadErrorReportButton(final URI lobbyUri, final LoggerRecord logRecord) {
    // Set upload button to be visible only if the logging is greater than a 'warning'.
    // Warning logging should tell a user how to correct the error, and it should be something
    // that is 'normal' (but maybe not happy, like no internet) and something they can fix
    // (or perhaps something that we simply can never fix). Hence, for warning we want to inform
    // the user that the problem happened, how to fix it, and let them create a bug report manually.
    // An error with a known cause is such a problem too.
    INSTANCE.uploadButton.setVisible(
        logRecord.isError() && KnownCause.find(logRecord.getExceptions()).isEmpty());

    final ErrorReportClient errorReportClient = ErrorReportClient.newClient(lobbyUri);

    // replace button upload action to use the new log record object
    if (INSTANCE.uploadButton.getActionListeners().length > 0) {
      INSTANCE.uploadButton.removeActionListener(INSTANCE.uploadButton.getActionListeners()[0]);
    }
    INSTANCE.uploadButton.addActionListener(
        e -> {
          hide();
          UploadDecisionModule.processUploadDecision(windowReference, errorReportClient, logRecord);
        });
  }

  private void hide() {
    windowReference.setVisible(false);
    isVisible.set(false);
  }
}
