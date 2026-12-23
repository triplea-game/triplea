package org.triplea.debug.error.reporting;

import games.strategy.engine.framework.I18n;
import games.strategy.triplea.EngineImageLoader;
import java.awt.Component;
import javax.annotation.Nullable;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import org.triplea.http.client.error.report.ErrorReportClient;
import org.triplea.swing.JButtonBuilder;
import org.triplea.swing.JFrameBuilder;
import org.triplea.swing.JLabelBuilder;
import org.triplea.swing.JTextAreaBuilder;
import org.triplea.swing.jpanel.JPanelBuilder;

class StackTraceReportSwingView implements StackTraceReportView {

  private final JFrame window =
      JFrameBuilder.builder()
          .title(I18n.text("lobby.StackTraceReportSwingView.title"))
          .iconImage(EngineImageLoader.loadFrameIcon())
          .size(600, 450)
          .minSize(300, 350)
          .alwaysOnTop()
          .build();

  private final JTextArea userDescriptionField =
      JTextAreaBuilder.builder().toolTip(helpText()).build();

  private final JButton submitButton =
      new JButtonBuilder()
          .title(I18n.text("lobby.StackTraceReportSwingView.upload"))
          .biggerFont()
          .toolTip(I18n.text("lobby.StackTraceReportSwingView.upload.tooltip"))
          .build();

  private final JButton previewButton =
      new JButtonBuilder()
          .title(I18n.text("lobby.StackTraceReportSwingView.preview"))
          .toolTip(I18n.text("lobby.StackTraceReportSwingView.preview.tooltip"))
          .build();

  private final JButton cancelButton =
      new JButtonBuilder()
          .title(I18n.text("lobby.StackTraceReportSwingView.cancel"))
          .toolTip(I18n.text("lobby.StackTraceReportSwingView.cancel.tooltip"))
          .build();

  StackTraceReportSwingView(@Nullable final Component parentWindow) {
    window.setLocationRelativeTo(parentWindow);
    window
        .getContentPane()
        .add(
            new JPanelBuilder()
                .borderLayout()
                .addNorth(
                    new JPanelBuilder()
                        .borderLayout()
                        .addWest(
                            JLabelBuilder.builder()
                                .border(5)
                                .html(
                                    I18n.text(
                                        "lobby.StackTraceReportSwingView.description",
                                        ErrorReportClient.MAX_REPORTS_PER_DAY))
                                .toolTip(helpText())
                                .build())
                        .addEast(
                            new JPanelBuilder()
                                .add(
                                    new JButtonBuilder()
                                        .title("(?)")
                                        .actionListener(
                                            () -> JOptionPane.showMessageDialog(window, helpText()))
                                        .build())
                                .build())
                        .build())
                .addCenter(userDescriptionField)
                .addSouth(buttonPanel())
                .build());
  }

  private static String helpText() {
    return I18n.text("lobby.StackTraceReportSwingView.help");
  }

  private JPanel buttonPanel() {
    return new JPanelBuilder()
        .border(10)
        .add(
            new JPanelBuilder()
                .borderLayout()
                .addWest(
                    new JPanelBuilder()
                        .boxLayoutHorizontal()
                        .add(submitButton)
                        .add(Box.createHorizontalStrut(30))
                        .add(previewButton)
                        .build())
                .addEast(
                    new JPanelBuilder()
                        .boxLayoutHorizontal()
                        .add(Box.createHorizontalStrut(70))
                        .add(cancelButton)
                        .build())
                .build())
        .build();
  }

  @Override
  public void bindActions(final StackTraceReportModel viewModel) {
    submitButton.addActionListener(e -> viewModel.submitAction());
    previewButton.addActionListener(e -> viewModel.previewAction());
    cancelButton.addActionListener(e -> viewModel.cancelAction());
  }

  @Override
  public void show() {
    window.setVisible(true);
  }

  @Override
  public void close() {
    window.dispose();
  }

  @Override
  public String readUserDescription() {
    return userDescriptionField.getText();
  }
}
