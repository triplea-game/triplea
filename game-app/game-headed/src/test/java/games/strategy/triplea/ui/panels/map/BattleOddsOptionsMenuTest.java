package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.triplea.odds.calculator.BattleOddsOptions;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.LossOrder;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.Option;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButton;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.LookAndFeel;
import javax.swing.UIManager;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class BattleOddsOptionsMenuTest extends AbstractClientSettingTestCase {
  @Test
  void anEmptyFieldOrZeroMeansNever() {
    assertThat(BattleOddsOptionsMenu.thresholdFrom("  ")).hasValue(BattleOddsOptions.NEVER);
    assertThat(BattleOddsOptionsMenu.thresholdFrom("0")).hasValue(BattleOddsOptions.NEVER);
  }

  @Test
  void aTypedNumberIsTakenAsItIs() {
    assertThat(BattleOddsOptionsMenu.thresholdFrom(" 12 ")).hasValue(12);
  }

  @Test
  void anythingElseLeavesTheCardAsItWas() {
    assertThat(BattleOddsOptionsMenu.thresholdFrom("abc")).isEmpty();
    assertThat(BattleOddsOptionsMenu.thresholdFrom("-2")).isEmpty();
  }

  @Test
  void aNumberCountsOnceTheMenuCloses() {
    final AtomicReference<BattleOddsOptions> chosen = new AtomicReference<>();
    final JPopupMenu menu = menu(EnumSet.of(Option.RETREAT_AFTER_ROUND), chosen);

    find(menu, JTextField.class).setText("3");
    assertThat(chosen.get()).isNull();
    menu.setVisible(false);
    for (final PopupMenuListener listener : menu.getPopupMenuListeners()) {
      listener.popupMenuWillBecomeInvisible(new PopupMenuEvent(menu));
    }

    assertThat(chosen.get().retreatAfterRound()).isEqualTo(3);
  }

  @Test
  void eachChangeKeepsTheOnesBefore() {
    final AtomicReference<BattleOddsOptions> chosen = new AtomicReference<>();
    final JPopupMenu menu =
        menu(EnumSet.of(Option.ATTACKER_LOSS_ORDER, Option.RETREAT_WHEN_ONLY_AIR_LEFT), chosen);

    radioButton(menu, LossOrder.TANKS_LAST.text()).doClick();
    find(menu, JCheckBox.class).doClick();

    assertThat(chosen.get().attackerLossOrder()).isEqualTo(LossOrder.TANKS_LAST);
    assertThat(chosen.get().retreatWhenOnlyAirLeft()).isTrue();
  }

  @Test
  void resetWinsOverANumberJustTyped() {
    final AtomicReference<BattleOddsOptions> chosen = new AtomicReference<>();
    final JPopupMenu menu = menu(EnumSet.of(Option.RETREAT_AFTER_ROUND), chosen);

    find(menu, JTextField.class).setText("3");
    find(menu, JButton.class).doClick();

    assertThat(chosen.get()).isNull();
  }

  @Test
  void theAiPausesCountOnceTheMenuCloses() {
    ClientSetting.aiCombatStepPauseDuration.setValue(1000);
    ClientSetting.aiMovePauseDuration.setValue(300);
    final JPopupMenu menu = BattleOddsOptionsMenu.forWatching();
    final List<JTextField> fields = all(menu, JTextField.class);
    assertThat(fields).extracting(JTextField::getText).containsExactly("1000", "300");

    fields.getFirst().setText("250");
    fields.getLast().setText("");
    assertThat(ClientSetting.aiCombatStepPauseDuration.getValueOrThrow()).isEqualTo(1000);
    for (final PopupMenuListener listener : menu.getPopupMenuListeners()) {
      listener.popupMenuWillBecomeInvisible(new PopupMenuEvent(menu));
    }

    assertThat(ClientSetting.aiCombatStepPauseDuration.getValueOrThrow()).isEqualTo(250);
    assertThat(ClientSetting.aiMovePauseDuration.getValueOrThrow()).isEqualTo(300);
  }

  @Test
  void anAiPauseStaysInTheRangeOfTheEngineSettings() {
    assertThat(BattleOddsOptionsMenu.pauseFrom(" 0 ")).hasValue(0);
    assertThat(BattleOddsOptionsMenu.pauseFrom("99999")).hasValue(3000);
    assertThat(BattleOddsOptionsMenu.pauseFrom("-1")).isEmpty();
    assertThat(BattleOddsOptionsMenu.pauseFrom("")).isEmpty();
  }

  @Test
  void theSettingsForBattlesAreInBothMenus() {
    for (final JPopupMenu menu :
        List.of(
            BattleOddsOptionsMenu.forWatching(),
            BattleOddsOptionsMenu.forFight(
                Set.of(), NOTHING_CHOSEN, chosen -> {}, () -> {}, false))) {
      assertThat(all(menu, JTextField.class)).hasSize(2);
      assertThat(all(menu, JCheckBox.class))
          .extracting(JCheckBox::getText)
          .contains(
              "Confirm defensive rolls", "Confirm enemy casualties", "Show battles as observer");
    }
  }

  @Test
  void playingInARowIsOffUntilItIsTicked() {
    final JPopupMenu menu =
        BattleOddsOptionsMenu.forFight(Set.of(), NOTHING_CHOSEN, chosen -> {}, () -> {}, true);
    assertThat(find(menu, JCheckBox.class).isSelected()).isFalse();

    find(menu, JCheckBox.class).doClick();

    assertThat(ClientSetting.playBattlesInARow.getValueOrThrow()).isTrue();
  }

  @Test
  void theDiceStopSpinningInTheMenuOfEitherSide() {
    final JPopupMenu menu =
        BattleOddsOptionsMenu.forFight(Set.of(), NOTHING_CHOSEN, chosen -> {}, () -> {}, false);
    assertThat(find(menu, JCheckBox.class).isSelected()).isTrue();

    find(menu, JCheckBox.class).doClick();

    assertThat(ClientSetting.spinBattleDice.getValueOrThrow()).isFalse();
  }

  @Test
  void theUnitSizeStartsAtMediumAndCanBeChanged() {
    final JPopupMenu menu = BattleOddsOptionsMenu.forWatching();
    assertThat(radioButton(menu, "Medium").isSelected()).isTrue();

    radioButton(menu, "Large").doClick();

    assertThat(ClientSetting.battleCardUnitSize.getValueOrThrow()).isEqualTo(48);
  }

  private static JRadioButton radioButton(final JPopupMenu menu, final String text) {
    return all(menu, JRadioButton.class).stream()
        .filter(button -> button.getText().equals(text))
        .findFirst()
        .orElseThrow();
  }

  @ParameterizedTest
  @MethodSource
  void theLookOfTheUnitsCanBeChanged(final String text, final ClientSetting<Boolean> setting) {
    final JPopupMenu menu =
        BattleOddsOptionsMenu.forFight(Set.of(), NOTHING_CHOSEN, chosen -> {}, () -> {}, false);
    final JCheckBox box =
        all(menu, JCheckBox.class).stream()
            .filter(checkBox -> checkBox.getText().equals(text))
            .findFirst()
            .orElseThrow();
    final boolean before = setting.getValueOrThrow();
    assertThat(box.isSelected()).isEqualTo(before);

    box.doClick();

    assertThat(setting.getValueOrThrow()).isEqualTo(!before);
  }

  static List<Arguments> theLookOfTheUnitsCanBeChanged() {
    return List.of(
        Arguments.of("Show support", ClientSetting.showBattleBoosts),
        Arguments.of("Show expected hits", ClientSetting.showExpectedHits),
        Arguments.of("One row per power", ClientSetting.battleUnitsInRows),
        Arguments.of("Classic battle window", ClientSetting.showBattleWindowBesideCard),
        Arguments.of("Shift+arrows move across battles", ClientSetting.stepAcrossBattles));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "com.formdev.flatlaf.FlatLightLaf",
        "com.formdev.flatlaf.FlatDarkLaf",
        "javax.swing.plaf.metal.MetalLookAndFeel",
        "javax.swing.plaf.nimbus.NimbusLookAndFeel"
      })
  void theMenuOfAFightIsDarkOnEveryLookAndFeel(final String lookAndFeel) throws Exception {
    final LookAndFeel before = UIManager.getLookAndFeel();
    try {
      UIManager.setLookAndFeel(lookAndFeel);
      final JPopupMenu menu =
          BattleOddsOptionsMenu.forFight(
              EnumSet.allOf(Option.class), NOTHING_CHOSEN, chosen -> {}, () -> {}, true);
      menu.setSize(menu.getPreferredSize());
      final BufferedImage image =
          new BufferedImage(menu.getWidth(), menu.getHeight(), BufferedImage.TYPE_INT_RGB);
      menu.setDoubleBuffered(false);
      menu.printAll(image.createGraphics());

      assertThat(brightness(new Color(image.getRGB(4, menu.getHeight() / 2)))).isLessThan(0.3f);
      assertThat(brightness(new Color(image.getRGB(menu.getWidth() - 4, 4)))).isLessThan(0.3f);
    } finally {
      UIManager.setLookAndFeel(before);
    }
  }

  @Test
  void theMenuOfAFightHasLightTextOnADarkBackground() {
    final JPopupMenu menu =
        BattleOddsOptionsMenu.forFight(
            EnumSet.allOf(Option.class), NOTHING_CHOSEN, chosen -> {}, () -> {}, true);

    assertThat(brightness(menu.getBackground())).isLessThan(0.3f);
    assertThat(
            Stream.of(JLabel.class, JToggleButton.class, JButton.class, JTextField.class)
                .map(type -> find(menu, type)))
        .allSatisfy(
            component -> {
              assertThat(brightness(component.getForeground())).isGreaterThan(0.9f);
              assertThat(component.isOpaque() ? brightness(component.getBackground()) : 0)
                  .isLessThan(0.3f);
            });
  }

  @Test
  void theChoiceUnderTheMouseIsHighlighted() {
    final JCheckBox box =
        find(
            BattleOddsOptionsMenu.forFight(Set.of(), NOTHING_CHOSEN, chosen -> {}, () -> {}, true),
            JCheckBox.class);
    final Color usual = box.getBackground();

    box.getModel().setRollover(true);
    assertThat(brightness(box.getBackground())).isGreaterThan(brightness(usual));

    box.getModel().setRollover(false);
    assertThat(box.getBackground()).isEqualTo(usual);
  }

  private static float brightness(final Color color) {
    return Color.RGBtoHSB(color.getRed(), color.getGreen(), color.getBlue(), null)[2];
  }

  private static final BattleOddsOptions NOTHING_CHOSEN =
      new BattleOddsOptions(
          false,
          BattleOddsOptions.NEVER,
          BattleOddsOptions.NEVER,
          false,
          LossOrder.DEFAULT,
          LossOrder.DEFAULT);

  private static JPopupMenu menu(
      final Set<Option> options, final AtomicReference<BattleOddsOptions> chosen) {
    return BattleOddsOptionsMenu.forFight(
        options, NOTHING_CHOSEN, chosen::set, () -> chosen.set(null), false);
  }

  private static <T> T find(final Container container, final Class<T> type) {
    return all(container, type).getFirst();
  }

  private static <T> List<T> all(final Container container, final Class<T> type) {
    final List<T> found = new ArrayList<>();
    for (final Component component : container.getComponents()) {
      if (type.isInstance(component)) {
        found.add(type.cast(component));
      } else if (component instanceof Container inner) {
        found.addAll(all(inner, type));
      }
    }
    return found;
  }
}
