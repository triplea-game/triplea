package games.strategy.triplea.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Component;
import java.awt.Container;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/** Checks that the controls send their edits, and that the row stores and undoes them. */
final class SettingRowTest extends AbstractClientSettingTestCase {
  private final AtomicInteger flushes = new AtomicInteger();

  private SettingRow newRow(final SelectionComponent<JComponent> component) {
    return new SettingRow(component, flushes::incrementAndGet);
  }

  @Test
  void clickingASwitchStoresAtOnceAndUndoPutsItBack() throws Exception {
    ClientSetting.showBattleTuv.setValue(true);
    SwingUtilities.invokeAndWait(
        () -> {
          final SettingRow row =
              newRow(SelectionComponentFactory.toggle(ClientSetting.showBattleTuv));
          final JCheckBox control = (JCheckBox) row.getControl();

          control.doClick();

          assertThat(ClientSetting.showBattleTuv.getValueOrThrow()).isFalse();
          assertThat(row.getStatus().text()).isEqualTo("\u2713 Saved \u00b7 was on");
          assertThat(flushes).hasValue(1);

          row.undo();

          assertThat(ClientSetting.showBattleTuv.getValueOrThrow()).isTrue();
          assertThat(control.isSelected()).isTrue();
          assertThat(row.getStatus()).isEqualTo(RowStatus.NONE);
        });
  }

  @Test
  void rowFollowsAChangeFromElsewhereUntilItIsDisposed() throws Exception {
    ClientSetting.showBattleTuv.setValue(true);
    SwingUtilities.invokeAndWait(
        () -> {
          final SettingRow row =
              newRow(SelectionComponentFactory.toggle(ClientSetting.showBattleTuv));
          final JCheckBox control = (JCheckBox) row.getControl();

          ClientSetting.showBattleTuv.setValue(false);
          assertThat(control.isSelected()).isFalse();
          assertThat(row.getStatus()).isEqualTo(RowStatus.NONE);

          row.dispose();
          ClientSetting.showBattleTuv.setValue(true);
          assertThat(control.isSelected()).as("no longer listens").isFalse();
        });
  }

  @Test
  void turningAllOffIsOneUndo() throws Exception {
    ClientSetting.showBattleTuv.setValue(true);
    ClientSetting.showAaFlyoverWarning.setValue(true);
    SwingUtilities.invokeAndWait(
        () -> {
          final SettingRow row =
              newRow(
                  SelectionComponentFactory.toggles(
                      Map.of(
                          "TUV", ClientSetting.showBattleTuv,
                          "AA", ClientSetting.showAaFlyoverWarning)));

          findButton(row.getControl(), "None").doClick();
          assertThat(ClientSetting.showBattleTuv.getValueOrThrow()).isFalse();
          assertThat(ClientSetting.showAaFlyoverWarning.getValueOrThrow()).isFalse();

          row.undo();
          assertThat(ClientSetting.showBattleTuv.getValueOrThrow()).isTrue();
          assertThat(ClientSetting.showAaFlyoverWarning.getValueOrThrow()).isTrue();
        });
  }

  @Test
  void statusNamesTheUnitOfTheOldNumber() throws Exception {
    ClientSetting.uiScalePercent.setValue(120);
    SwingUtilities.invokeAndWait(
        () -> {
          final SettingRow row =
              newRow(
                  SelectionComponentFactory.intValueRange(
                      ClientSetting.uiScalePercent, 75, 250, "%"));

          row.resetToDefault();

          assertThat(row.getStatus().text()).isEqualTo("\u2713 Saved \u00b7 was 120%");
        });
  }

  @Test
  void numberStillWaitingForThePauseIsStoredWhenTheWindowCloses() throws Exception {
    ClientSetting.arrowKeyScrollSpeed.setValue(70);
    SwingUtilities.invokeAndWait(
        () -> {
          final SettingRow row =
              newRow(
                  SelectionComponentFactory.intValueRange(
                      ClientSetting.arrowKeyScrollSpeed, 0, 500, ""));

          ((JSpinner) row.getControl()).setValue(90);
          assertThat(ClientSetting.arrowKeyScrollSpeed.getValueOrThrow()).isEqualTo(70);
          row.finishEdit();

          assertThat(ClientSetting.arrowKeyScrollSpeed.getValueOrThrow()).isEqualTo(90);
        });
  }

  @Test
  void spinnerFallsBackToTheStoredNumberAndNotToAnOlderOne() throws Exception {
    ClientSetting.arrowKeyScrollSpeed.setValue(70);
    SwingUtilities.invokeAndWait(
        () -> {
          final SettingRow row =
              newRow(
                  SelectionComponentFactory.intValueRange(
                      ClientSetting.arrowKeyScrollSpeed, 0, 500, ""));
          final JSpinner spinner = (JSpinner) row.getControl();

          spinner.setValue(80);
          EditTriggers.getTextField(spinner).setText("90");
          row.finishEdit();

          assertThat(ClientSetting.arrowKeyScrollSpeed.getValueOrThrow()).isEqualTo(90);
          assertThat(spinner.getValue()).isEqualTo(90);
        });
  }

  @Test
  void numberOutOfRangeShowsTheRangeAndIsNotStored() throws Exception {
    ClientSetting.arrowKeyScrollSpeed.setValue(70);
    SwingUtilities.invokeAndWait(
        () -> {
          final SettingRow row =
              newRow(
                  SelectionComponentFactory.intValueRange(
                      ClientSetting.arrowKeyScrollSpeed, 0, 500, ""));
          final JSpinner spinner = (JSpinner) row.getControl();

          spinner.setValue(80);
          EditTriggers.getTextField(spinner).setText("9000");
          row.finishEdit();

          assertThat(row.getStatus().text()).isEqualTo("Not saved: enter a number from 0 to 500.");
          assertThat(ClientSetting.arrowKeyScrollSpeed.getValueOrThrow()).isEqualTo(70);
        });
  }

  @Test
  void resetToDefaultStoresTheDefaultAndCanBeUndone() throws Exception {
    ClientSetting.arrowKeyScrollSpeed.setValue(200);
    SwingUtilities.invokeAndWait(
        () -> {
          final SettingRow row =
              newRow(
                  SelectionComponentFactory.intValueRange(
                      ClientSetting.arrowKeyScrollSpeed, 0, 500, ""));

          row.resetToDefault();

          assertThat(ClientSetting.arrowKeyScrollSpeed.getValueOrThrow()).isEqualTo(70);
          assertThat(row.getStatus().text()).isEqualTo("\u2713 Saved \u00b7 was 200");
        });
  }

  @Test
  void editedCredentialsWaitForTheirButton() throws Exception {
    ClientSetting.emailServerHost.setValue("smtp.example.com");
    SwingUtilities.invokeAndWait(
        () -> {
          final SettingRow row =
              newRow(
                  SelectionComponentFactory.emailSettings(
                      ClientSetting.emailServerHost,
                      ClientSetting.emailServerPort,
                      ClientSetting.emailServerSecurity,
                      ClientSetting.emailUsername,
                      ClientSetting.emailPassword));

          row.resetToDefault();

          assertThat(ClientSetting.emailServerHost.getValueOrThrow()).isEqualTo("smtp.example.com");
          assertThat(row.getStatus().text())
              .isEqualTo("Not saved yet. Click Save to keep your changes.");
        });
  }

  @Test
  void suggestedEmailPortIsNotAnUnsavedChange() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          final SettingRow row =
              newRow(
                  SelectionComponentFactory.emailSettings(
                      ClientSetting.emailServerHost,
                      ClientSetting.emailServerPort,
                      ClientSetting.emailServerSecurity,
                      ClientSetting.emailUsername,
                      ClientSetting.emailPassword));

          row.resetToDefault();

          assertThat(row.getStatus()).isEqualTo(RowStatus.NONE);
        });
  }

  @Test
  void usingTheSystemProxyIsConfirmedAlthoughItChangesHostAndPortToo() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          final SettingRow row =
              newRow(
                  SelectionComponentFactory.proxySettings(
                      ClientSetting.proxyChoice, ClientSetting.proxyHost, ClientSetting.proxyPort));

          children(row.getControl())
              .filter(JRadioButton.class::isInstance)
              .map(JRadioButton.class::cast)
              .filter(button -> button.getText().equals("Use System Settings"))
              .forEach(AbstractButton::doClick);

          assertThat(row.getStatus().text()).startsWith("\u2713 Saved \u00b7 was None");
        });
  }

  private static JButton findButton(final Container container, final String text) {
    return children(container)
        .filter(JButton.class::isInstance)
        .map(JButton.class::cast)
        .filter(button -> button.getText().equals(text))
        .findAny()
        .orElseThrow();
  }

  private static Stream<Component> children(final Container container) {
    return Stream.of(container.getComponents())
        .flatMap(
            child ->
                Stream.concat(
                    Stream.of(child),
                    child instanceof Container nested ? children(nested) : Stream.empty()));
  }
}
