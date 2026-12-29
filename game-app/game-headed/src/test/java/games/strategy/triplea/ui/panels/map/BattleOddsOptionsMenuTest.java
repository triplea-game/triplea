package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.triplea.odds.calculator.BattleOddsOptions;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.LossOrder;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.Option;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButton;
import javax.swing.JTextField;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import org.junit.jupiter.api.Test;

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

    all(menu, JRadioButton.class).getLast().doClick();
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
  void playingInARowIsOffUntilItIsTicked() {
    final JPopupMenu menu =
        BattleOddsOptionsMenu.forFight(Set.of(), NOTHING_CHOSEN, chosen -> {}, () -> {}, true);
    assertThat(find(menu, JCheckBox.class).isSelected()).isFalse();

    find(menu, JCheckBox.class).doClick();

    assertThat(ClientSetting.playBattlesInARow.getValueOrThrow()).isTrue();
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
