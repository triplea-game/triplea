package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.framework.I18n;
import games.strategy.triplea.odds.calculator.BattleOddsOptions;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.LossOrder;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.Option;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButton;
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

  /** All the options at once. The menu stays open while they are changed. */
  static JPopupMenu forFight(
      final Set<Option> options,
      final BattleOddsOptions current,
      final Consumer<BattleOddsOptions> chosen,
      final Runnable reset,
      final boolean offersPlayInARow) {
    final AtomicReference<BattleOddsOptions> latest = new AtomicReference<>(current);
    final Consumer<UnaryOperator<BattleOddsOptions>> change =
        changed -> chosen.accept(latest.updateAndGet(changed));
    final JPopupMenu menu = new JPopupMenu();
    final JPanel panel = new JPanel(new GridBagLayout());
    panel.setBorder(BorderFactory.createEmptyBorder(4, 8, 6, 8));
    String heading = "";
    for (final Option option : options) {
      if (!BattleOddsCardDrawer.groupHeading(option).equals(heading)) {
        heading = BattleOddsCardDrawer.groupHeading(option);
        final JLabel label = new JLabel(heading);
        label.setFont(label.getFont().deriveFont(Font.BOLD));
        addRow(panel, label, null);
      }
      final String text = BattleOddsCardDrawer.optionLabel(option);
      switch (option) {
        case ATTACKER_LOSS_ORDER ->
            addLossOrders(
                panel,
                current.attackerLossOrder(),
                order -> change.accept(o -> o.withAttackerLossOrder(order)));
        case DEFENDER_LOSS_ORDER ->
            addLossOrders(
                panel,
                current.defenderLossOrder(),
                order -> change.accept(o -> o.withDefenderLossOrder(order)));
        case RETREAT_AFTER_ROUND ->
            addRow(
                panel,
                new JLabel(text),
                thresholdField(
                    menu,
                    current.retreatAfterRound(),
                    round -> change.accept(o -> o.withRetreatAfterRound(round))));
        case RETREAT_WHEN_UNITS_LEFT ->
            addRow(
                panel,
                new JLabel(text),
                thresholdField(
                    menu,
                    current.retreatWhenUnitsLeft(),
                    units -> change.accept(o -> o.withRetreatWhenUnitsLeft(units))));
        case KEEP_ONE_ATTACKING_LAND_UNIT, RETREAT_WHEN_ONLY_AIR_LEFT -> {
          final boolean checked =
              option == Option.KEEP_ONE_ATTACKING_LAND_UNIT
                  ? current.keepOneAttackingLandUnit()
                  : current.retreatWhenOnlyAirLeft();
          final JCheckBox box = new JCheckBox(text, checked);
          box.addActionListener(e -> change.accept(o -> o.toggled(option)));
          addRow(panel, box, null);
        }
      }
    }
    final JButton resetButton = new JButton(I18n.text("calc.BattleOddsCardDrawer.resetOptions"));
    resetButton.addActionListener(
        e -> {
          // closing takes the numbers in the fields, so the reset comes after it
          menu.setVisible(false);
          reset.run();
        });
    addRow(panel, resetButton, null);
    final JLabel allBattles = new JLabel(I18n.text("calc.BattleCardDrawer.allBattles"));
    allBattles.setFont(allBattles.getFont().deriveFont(Font.BOLD));
    addRow(panel, allBattles, null);
    if (offersPlayInARow) {
      addRow(
          panel,
          settingBox("calc.BattleCardDrawer.playInARow", ClientSetting.playBattlesInARow),
          null);
    }
    addRow(panel, settingBox("calc.BattleCardDrawer.spinDice", ClientSetting.spinBattleDice), null);
    addRow(
        panel,
        settingBox("calc.BattleCardDrawer.showBoosts", ClientSetting.showBattleBoosts),
        null);
    addRow(
        panel,
        settingBox("calc.BattleCardDrawer.unitsInRows", ClientSetting.battleUnitsInRows),
        null);
    menu.add(panel);
    MapMenuStyle.apply(menu);
    return menu;
  }

  private static JCheckBox settingBox(final String textKey, final ClientSetting<Boolean> setting) {
    final JCheckBox box = new JCheckBox(I18n.text(textKey), setting.getValueOrThrow());
    box.addActionListener(e -> setting.setValueAndFlush(box.isSelected()));
    return box;
  }

  private static void addLossOrders(
      final JPanel panel, final LossOrder current, final Consumer<LossOrder> chosen) {
    final ButtonGroup group = new ButtonGroup();
    for (final LossOrder lossOrder : LossOrder.values()) {
      final JRadioButton button = new JRadioButton(lossOrder.text(), lossOrder == current);
      button.addActionListener(e -> chosen.accept(lossOrder));
      group.add(button);
      addRow(panel, button, null);
    }
  }

  /** Counts once the menu closes, as half a number could end the battle. */
  private static JTextField thresholdField(
      final JPopupMenu menu, final int current, final IntConsumer onChoice) {
    final JTextField field = new JTextField(thresholdInField(current), 3);
    field.addActionListener(e -> menu.setVisible(false));
    onClose(
        menu,
        () ->
            thresholdFrom(field.getText())
                .filter(threshold -> threshold != current)
                .ifPresent(onChoice::accept));
    return field;
  }

  private static String thresholdInField(final int threshold) {
    return threshold == BattleOddsOptions.NEVER ? "" : String.valueOf(threshold);
  }

  private static void onClose(final JPopupMenu menu, final Runnable action) {
    menu.addPopupMenuListener(
        new PopupMenuListener() {
          @Override
          public void popupMenuWillBecomeVisible(final PopupMenuEvent e) {
            // only closing matters
          }

          @Override
          public void popupMenuWillBecomeInvisible(final PopupMenuEvent e) {
            action.run();
          }

          @Override
          public void popupMenuCanceled(final PopupMenuEvent e) {
            // closing calls popupMenuWillBecomeInvisible too
          }
        });
  }

  private static void addRow(
      final JPanel panel, final JComponent component, final @Nullable JComponent field) {
    final GridBagConstraints constraints = new GridBagConstraints();
    constraints.gridx = 0;
    constraints.anchor = GridBagConstraints.WEST;
    constraints.weightx = 1;
    constraints.gridwidth = field == null ? 2 : 1;
    panel.add(component, constraints);
    if (field != null) {
      constraints.gridx = 1;
      constraints.weightx = 0;
      constraints.insets = new Insets(1, 12, 1, 0);
      panel.add(field, constraints);
    }
  }

  /** A field to type the number into, as in the full calculator; empty means never. */
  private static JPopupMenu numberField(final int current, final IntConsumer onChoice) {
    final JTextField field = new JTextField(thresholdInField(current), 4);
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
