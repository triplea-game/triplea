package games.strategy.triplea.ui.panels.map;

import games.strategy.triplea.odds.calculator.BattleOddsOptions;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.LossOrder;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.Option;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

/** The choices of a menu row on an expanded battle odds card. */
final class BattleOddsOptionsMenu {
  private BattleOddsOptionsMenu() {}

  static JPopupMenu forOption(
      final Option option,
      final BattleOddsOptions current,
      final Consumer<BattleOddsOptions> chosen) {
    return switch (option) {
      case RETREAT_AFTER_ROUND ->
          numberField(
              current.retreatAfterRound(),
              round -> chosen.accept(current.withRetreatAfterRound(round)));
      case RETREAT_WHEN_UNITS_LEFT ->
          numberField(
              current.retreatWhenUnitsLeft(),
              units -> chosen.accept(current.withRetreatWhenUnitsLeft(units)));
      case ATTACKER_LOSS_ORDER ->
          menu(
              List.of(LossOrder.values()),
              current.attackerLossOrder(),
              LossOrder::text,
              lossOrder -> chosen.accept(current.withAttackerLossOrder(lossOrder)));
      case DEFENDER_LOSS_ORDER ->
          menu(
              List.of(LossOrder.values()),
              current.defenderLossOrder(),
              LossOrder::text,
              lossOrder -> chosen.accept(current.withDefenderLossOrder(lossOrder)));
      default -> throw new IllegalArgumentException(option + " is a check box, not a menu");
    };
  }

  /** A field to type the number into, as in the full calculator; empty means never. */
  private static JPopupMenu numberField(final int current, final IntConsumer onChoice) {
    final JTextField field =
        new JTextField(current == BattleOddsOptions.NEVER ? "" : String.valueOf(current), 4);
    final JPopupMenu menu = new JPopupMenu();
    menu.add(field);
    field.addActionListener(e -> menu.setVisible(false));
    // clicking away keeps what was typed, the same as Enter
    menu.addPopupMenuListener(
        new PopupMenuListener() {
          @Override
          public void popupMenuWillBecomeVisible(final PopupMenuEvent e) {
            SwingUtilities.invokeLater(
                () -> {
                  field.requestFocusInWindow();
                  field.selectAll();
                });
          }

          @Override
          public void popupMenuWillBecomeInvisible(final PopupMenuEvent e) {
            thresholdFrom(field.getText())
                .filter(threshold -> threshold != current)
                .ifPresent(onChoice::accept);
          }

          @Override
          public void popupMenuCanceled(final PopupMenuEvent e) {
            // closing calls popupMenuWillBecomeInvisible too
          }
        });
    return menu;
  }

  /** Empty or 0 means never; anything that isn't a number leaves the card as it was. */
  static Optional<Integer> thresholdFrom(final String text) {
    final String trimmed = text.strip();
    if (trimmed.isEmpty()) {
      return Optional.of(BattleOddsOptions.NEVER);
    }
    try {
      final int threshold = Integer.parseInt(trimmed);
      if (threshold < 0) {
        return Optional.empty();
      }
      return Optional.of(threshold == 0 ? BattleOddsOptions.NEVER : threshold);
    } catch (final NumberFormatException e) {
      return Optional.empty();
    }
  }

  private static <T> JPopupMenu menu(
      final List<T> choices,
      final T selected,
      final Function<T, String> text,
      final Consumer<T> onChoice) {
    final JPopupMenu menu = new JPopupMenu();
    for (final T choice : choices) {
      final JRadioButtonMenuItem item =
          new JRadioButtonMenuItem(text.apply(choice), choice.equals(selected));
      item.addActionListener(e -> onChoice.accept(choice));
      menu.add(item);
    }
    return menu;
  }
}
