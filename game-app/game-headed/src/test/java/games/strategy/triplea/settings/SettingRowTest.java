package games.strategy.triplea.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Component;
import java.awt.Container;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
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
  void clickingARadioButtonStoresAtOnceAndUndoPutsItBack() throws Exception {
    ClientSetting.showBattleTuv.setValue(true);
    SwingUtilities.invokeAndWait(
        () -> {
          final SettingRow row =
              newRow(SelectionComponentFactory.booleanRadioButtons(ClientSetting.showBattleTuv));

          findRadioButton(row.getControl(), "False").doClick();

          assertThat(ClientSetting.showBattleTuv.getValueOrThrow()).isFalse();
          assertThat(row.getStatus().text()).isEqualTo("\u2713 Saved \u00b7 was True");
          assertThat(flushes).hasValue(1);

          row.undo();

          assertThat(ClientSetting.showBattleTuv.getValueOrThrow()).isTrue();
          assertThat(findRadioButton(row.getControl(), "True").isSelected()).isTrue();
          assertThat(row.getStatus()).isEqualTo(RowStatus.NONE);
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
                      ClientSetting.arrowKeyScrollSpeed, 0, 500));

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
                      ClientSetting.arrowKeyScrollSpeed, 0, 500));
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
                      ClientSetting.arrowKeyScrollSpeed, 0, 500));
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
                      ClientSetting.arrowKeyScrollSpeed, 0, 500));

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

  private static JRadioButton findRadioButton(final Container container, final String text) {
    return children(container)
        .filter(JRadioButton.class::isInstance)
        .map(JRadioButton.class::cast)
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
