package games.strategy.triplea.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

final class SettingEditTest extends AbstractClientSettingTestCase {
  private static final String SAVED = "\u2713 Saved";
  private static final String WAS = SAVED + " \u00b7 was ";

  @Test
  void changedValueSaysWhatItWasAndCanBeUndone() {
    ClientSetting.arrowKeyScrollSpeed.setValue(70);
    final var tracked = TrackedSetting.of(ClientSetting.arrowKeyScrollSpeed, String::valueOf);
    final SettingEdit edit = SettingEdit.of(tracked.enter(90));

    final RowStatus status = edit.statusAfter(RowStatus.NONE);
    edit.store();

    assertThat(status.text()).isEqualTo(WAS + "70");
    assertThat(ClientSetting.arrowKeyScrollSpeed.getValueOrThrow()).isEqualTo(90);
    status.undoable().forEach(EnteredValue::restoreOriginal);
    assertThat(ClientSetting.arrowKeyScrollSpeed.getValueOrThrow()).isEqualTo(70);
  }

  @Test
  void secondEditStillRefersToTheValueFromWhenTheWindowOpened() {
    ClientSetting.arrowKeyScrollSpeed.setValue(70);
    final var tracked = TrackedSetting.of(ClientSetting.arrowKeyScrollSpeed, String::valueOf);
    final SettingEdit first = SettingEdit.of(tracked.enter(71));
    final RowStatus afterFirst = first.statusAfter(RowStatus.NONE);
    first.store();

    final SettingEdit second = SettingEdit.of(tracked.enter(72));

    assertThat(second.statusAfter(afterFirst).text()).isEqualTo(WAS + "70");
  }

  @Test
  void changingBackByHandIsSavedWithNothingToUndo() {
    ClientSetting.showBattleTuv.setValue(true);
    final var tracked = TrackedSetting.of(ClientSetting.showBattleTuv, String::valueOf);
    final SettingEdit off = SettingEdit.of(tracked.enter(false));
    final RowStatus afterOff = off.statusAfter(RowStatus.NONE);
    off.store();

    final RowStatus status = SettingEdit.of(tracked.enter(true)).statusAfter(afterOff);

    assertThat(status.text()).isEqualTo(SAVED);
    assertThat(status.undoable()).isEmpty();
  }

  @Test
  void leavingAControlWithoutAChangeKeepsWhatTheRowSays() {
    ClientSetting.arrowKeyScrollSpeed.setValue(70);
    final var tracked = TrackedSetting.of(ClientSetting.arrowKeyScrollSpeed, String::valueOf);
    final SettingEdit change = SettingEdit.of(tracked.enter(90));
    final RowStatus afterChange = change.statusAfter(RowStatus.NONE);
    change.store();

    final SettingEdit sameAgain = SettingEdit.of(tracked.enter(90));

    assertThat(sameAgain.hasChanges()).isFalse();
    assertThat(sameAgain.statusAfter(afterChange)).isEqualTo(afterChange);
  }

  @Test
  void valueThatFailsValidationShowsTheReasonAndIsNotAChange() {
    final Path missing = Path.of("/no/such/folder/for/maps");
    final var tracked = TrackedSetting.of(ClientSetting.mapFolderOverride, Path::toString);

    final SettingEdit edit = SettingEdit.of(tracked.enter(missing));

    assertThat(edit.hasChanges()).isFalse();
    assertThat(edit.statusAfter(RowStatus.NONE).text())
        .startsWith("Invalid path")
        .endsWith("/no/such/folder/for/maps");
  }

  @Test
  void correctingABadValueBringsBackTheStatusOfTheEarlierChange() {
    ClientSetting.arrowKeyScrollSpeed.setValue(70);
    final var tracked = TrackedSetting.of(ClientSetting.arrowKeyScrollSpeed, String::valueOf);
    final SettingEdit change = SettingEdit.of(tracked.enter(90));
    change.store();
    final RowStatus afterBadValue =
        SettingEdit.notSaved("enter a number").statusAfter(RowStatus.NONE);

    assertThat(afterBadValue.text()).isEqualTo("enter a number");
    assertThat(change.statusAfter(afterBadValue).text()).isEqualTo(WAS + "70");
  }

  @Test
  void hiddenValuesNeverShowButCanBeUndone() {
    ClientSetting.emailPassword.setValue("hunter2".toCharArray());
    final var tracked = TrackedSetting.hidden(ClientSetting.emailPassword);

    final RowStatus status =
        SettingEdit.of(tracked.enter("swordfish".toCharArray())).statusAfter(RowStatus.NONE);

    assertThat(status.text()).isEqualTo(SAVED);
    assertThat(status.undoable()).hasSize(1);
  }

  @Test
  void sameCredentialsAreNoChange() {
    ClientSetting.emailPassword.setValue("hunter2".toCharArray());
    final var tracked = TrackedSetting.hidden(ClientSetting.emailPassword);

    assertThat(SettingEdit.of(tracked.enter("hunter2".toCharArray())).hasChanges()).isFalse();
  }

  @Test
  void replacedLoginOffersNoUndo() {
    final var tracked = TrackedSetting.hidden(ClientSetting.tripleaForumUserId);

    final RowStatus status =
        SettingEdit.of(tracked.enter(42)).withoutUndo().statusAfter(RowStatus.NONE);

    assertThat(status.text()).isEqualTo(SAVED);
    assertThat(status.undoable()).isEmpty();
  }

  @Test
  void unsetValuesOfOneRowAreSummedUp() {
    final var host = TrackedSetting.of(ClientSetting.proxyHost, String::toString);
    final var port = TrackedSetting.of(ClientSetting.proxyPort, String::valueOf);

    final SettingEdit edit = SettingEdit.of(host.enter("proxy.example.com"), port.enter(8080));

    assertThat(edit.statusAfter(RowStatus.NONE).text()).isEqualTo(WAS + "not set");
  }

  @Test
  void combinedEditCoversEveryPartOfTheRow() {
    ClientSetting.arrowKeyScrollSpeed.setValue(70);
    ClientSetting.wheelScrollAmount.setValue(60);
    final var arrows = TrackedSetting.of(ClientSetting.arrowKeyScrollSpeed, String::valueOf);
    final var wheel = TrackedSetting.of(ClientSetting.wheelScrollAmount, String::valueOf);

    final SettingEdit edit =
        SettingEdit.combine(
            List.of(SettingEdit.of(arrows.enter(90)), SettingEdit.of(wheel.enter(80))));

    assertThat(edit.statusAfter(RowStatus.NONE).text()).isEqualTo(WAS + "70, 60");
  }

  @Test
  void manyChangedValuesAreNotListedButCanBeUndone() {
    final List<SettingEdit> parts =
        IntStream.of(1, 2, 3, 4, 5)
            .mapToObj(
                number ->
                    SettingEdit.of(
                        TrackedSetting.of(ClientSetting.showBattleTuv, on -> "Sound " + number)
                            .enter(!ClientSetting.showBattleTuv.getValueOrThrow())))
            .toList();

    final RowStatus status = SettingEdit.combine(parts).statusAfter(RowStatus.NONE);

    assertThat(status.text()).isEqualTo(SAVED);
    assertThat(status.undoable()).hasSize(5);
  }

  @Test
  void noteFollowsOnItsOwnLine() {
    ClientSetting.lookAndFeel.setValue("Dark");
    final var tracked = TrackedSetting.of(ClientSetting.lookAndFeel, String::toString);

    final SettingEdit edit = SettingEdit.of(tracked.enter("Light")).withNote("Restart TripleA.");

    assertThat(edit.statusAfter(RowStatus.NONE).text()).isEqualTo(WAS + "Dark\nRestart TripleA.");
  }
}
