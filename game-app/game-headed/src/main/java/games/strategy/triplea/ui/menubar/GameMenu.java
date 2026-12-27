package games.strategy.triplea.ui.menubar;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.properties.PropertiesUi;
import games.strategy.engine.framework.ClientGame;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.IGame;
import games.strategy.engine.framework.system.SystemProperties;
import games.strategy.engine.player.Player;
import games.strategy.engine.random.IRandomStats;
import games.strategy.engine.random.PlainRandomSource;
import games.strategy.engine.random.RandomStatsDetails;
import games.strategy.engine.random.RandomStatsPanel;
import games.strategy.triplea.ai.AiPause;
import games.strategy.triplea.odds.calculator.BattleCalculatorDialog;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.settings.SettingsWindow;
import games.strategy.triplea.ui.PoliticalStateOverview;
import games.strategy.triplea.ui.TripleAFrame;
import games.strategy.triplea.ui.UiContext;
import games.strategy.triplea.ui.VerifiedRandomNumbersDialog;
import games.strategy.triplea.ui.statistics.StatisticsDialog;
import java.awt.Dimension;
import java.awt.GridBagLayout;
import java.awt.Toolkit;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.experimental.UtilityClass;
import org.triplea.sound.SoundOptions;
import org.triplea.swing.IntTextField;
import org.triplea.swing.JMenuBuilder;
import org.triplea.swing.JMenuItemBuilder;
import org.triplea.swing.JMenuItemCheckBoxBuilder;
import org.triplea.swing.jpanel.GridBagConstraintsAnchor;
import org.triplea.swing.jpanel.GridBagConstraintsBuilder;
import org.triplea.swing.jpanel.GridBagConstraintsFill;
import org.triplea.swing.key.binding.KeyCode;

@UtilityClass
final class GameMenu {

  @AllArgsConstructor(access = AccessLevel.PRIVATE)
  @Getter
  public enum Mnemonic {
    ENGINE_SETTINGS(KeyCode.E),
    SHOW_GAME(KeyCode.G),
    PLAN_TURN(KeyCode.N),
    PLAN_PURCHASE(KeyCode.C),
    SHOW_HISTORY(KeyCode.H),
    SHOW_HISTORY_MAC(KeyCode.Y),
    GAME_OPTIONS(KeyCode.O),
    SHOW_VERIFIED_DICE(KeyCode.V),
    BATTLE_CALCULATOR(KeyCode.B),
    ENABLE_EDIT_MODE(KeyCode.E),
    PAUSE_AI(KeyCode.I),
    SHOW_POLITICS_PANEL(KeyCode.P),
    USER_NOTIFICATIONS(KeyCode.U),
    SHOW_DICE_STATS(KeyCode.D),
    ROLL_DICE(KeyCode.R),
    GAME_STATISTICS(KeyCode.A);

    private final KeyCode mnemonicCode;

    public int getValue() {
      return mnemonicCode.getInputEventCode();
    }
  }

  static JMenu get(final TripleAFrame frame) {
    final GameData gameData = frame.getGame().getData();
    return new JMenuBuilder(
            I18n.text("game.GameMenu.game"), TripleAMenuBar.Mnemonic.GAME.getMnemonicCode())
        .addMenuItem(addEditMode(frame))
        .addMenuItemIf(
            !frame.getGame().getMessengers().isConnected()
                && frame.getLocalPlayers().getLocalPlayers().stream().anyMatch(Player::isAi),
            () -> addPauseAi(frame))
        .addSeparator()
        .addMenuItem(
            new JMenuItemBuilder(
                    I18n.text("game.GameMenu.engineSettings"),
                    Mnemonic.ENGINE_SETTINGS.getMnemonicCode())
                .actionListener(() -> SettingsWindow.INSTANCE.open(frame)))
        .addMenuItem(SoundOptions.buildGlobalSoundSwitchMenuItem())
        .addMenuItem(SoundOptions.buildSoundOptionsMenuItem())
        .addSeparator()
        .addMenuItem(
            addMenuItemWithHotkey(frame.getShowGameAction(), Mnemonic.SHOW_GAME.getMnemonicCode()))
        .addMenuItem(
            addMenuItemWithHotkey(
                frame.getShowHistoryAction(),
                // 'H' is a reserved hotkey in Mac, used to minimize apps use 'Y' instead for macOS.
                (SystemProperties.isMac() ? Mnemonic.SHOW_HISTORY_MAC : Mnemonic.SHOW_HISTORY)
                    .getMnemonicCode()))
        .addMenuItemIf(ClientSetting.showBetaFeatures.getValueOrThrow(), () -> addPlanTurn(frame))
        .addMenuItemIf(
            ClientSetting.showBetaFeatures.getValueOrThrow(), () -> addPlanPurchase(frame))
        .addSeparator()
        .addMenuItemIf(
            !gameData.getProperties().getEditableProperties().isEmpty(),
            () ->
                new JMenuItemBuilder(
                        I18n.text("game.GameMenu.gameOptions"),
                        Mnemonic.GAME_OPTIONS.getMnemonicCode())
                    .actionListener(
                        () -> {
                          final PropertiesUi ui =
                              new PropertiesUi(
                                  gameData.getProperties().getEditableProperties(), false);
                          JOptionPane.showMessageDialog(
                              frame,
                              ui,
                              I18n.text("game.GameMenu.gameOptions"),
                              JOptionPane.PLAIN_MESSAGE);
                        })
                    .build())
        .addMenuItemIf(
            frame.getGame() instanceof ClientGame,
            () ->
                new JMenuItemBuilder(
                        I18n.text("game.GameMenu.showVerifiedDice"),
                        Mnemonic.SHOW_VERIFIED_DICE.getMnemonicCode())
                    .actionListener(
                        () -> new VerifiedRandomNumbersDialog(frame.getRootPane()).setVisible(true))
                    .build())
        .addMenuItem(getShowPoliticsPanel(frame))
        .addMenuItem(getNotificationSettings(frame))
        .addMenuItem(addShowDiceStats(frame))
        .addMenuItem(addRollDice(frame))
        .addMenuItemIf(ClientSetting.showBetaFeatures.getValueOrThrow(), () -> addStatistics(frame))
        .addMenuItem(
            addMenuItemWithHotkey(
                I18n.text("game.GameMenu.battleCalculator"),
                () -> BattleCalculatorDialog.show(frame, null, frame.getGame().getData()),
                Mnemonic.BATTLE_CALCULATOR.getMnemonicCode()))
        .build();
  }

  private static JMenuItem addMenuItemWithHotkey(Action action, KeyCode keyCode) {
    return new JMenuItemBuilder(action, keyCode).accelerator(keyCode).build();
  }

  private static JMenuItem addMenuItemWithHotkey(
      final String title, final Runnable runnable, final KeyCode keyCode) {
    return new JMenuItemBuilder(title, keyCode)
        .accelerator(keyCode)
        .actionListener(runnable)
        .build();
  }

  private static JCheckBoxMenuItem addEditMode(final TripleAFrame frame) {
    KeyCode mnemonicAndAccelerator = Mnemonic.ENABLE_EDIT_MODE.getMnemonicCode();
    final JCheckBoxMenuItem editMode =
        new JMenuItemCheckBoxBuilder(
                I18n.text("game.GameMenu.enableEditMode"), mnemonicAndAccelerator)
            // dummy action as menu checkbox button model is linked to the frame
            .actionListener(selected -> {})
            .accelerator(mnemonicAndAccelerator)
            .build();
    editMode.setModel(frame.getEditModeButtonModel());
    return editMode;
  }

  private static JCheckBoxMenuItem addPlanTurn(final TripleAFrame frame) {
    final KeyCode mnemonicAndAccelerator = Mnemonic.PLAN_TURN.getMnemonicCode();
    final JCheckBoxMenuItem planTurn =
        new JMenuItemCheckBoxBuilder(I18n.text("game.GameMenu.planTurn"), mnemonicAndAccelerator)
            // dummy action as menu checkbox button model is linked to the planner
            .actionListener(selected -> {})
            .accelerator(mnemonicAndAccelerator)
            .build();
    planTurn.setModel(frame.getTurnPlanner().getSwitchModel());
    return planTurn;
  }

  private static JCheckBoxMenuItem addPauseAi(final TripleAFrame frame) {
    final KeyCode mnemonicAndAccelerator = Mnemonic.PAUSE_AI.getMnemonicCode();
    return new JMenuItemCheckBoxBuilder(I18n.text("game.GameMenu.pauseAi"), mnemonicAndAccelerator)
        .accelerator(mnemonicAndAccelerator)
        .actionListener(
            selected -> {
              if (selected) {
                AiPause.pause();
              } else {
                AiPause.resume();
              }
              frame.getBottomBar().setAiPaused(selected);
            })
        .build();
  }

  private static JMenuItem addPlanPurchase(final TripleAFrame frame) {
    // a menu item from JMenuItemBuilder stays enabled when its action is disabled
    final JMenuItem planPurchase = new JMenuItem(frame.getTurnPlanner().getPlanPurchaseAction());
    planPurchase.setMnemonic(Mnemonic.PLAN_PURCHASE.getValue());
    return planPurchase;
  }

  /**
   * Add a Politics Panel button to the game menu, this panel will show the current political
   * landscape as a reference, no actions on this panel.
   */
  private static JMenuItem getShowPoliticsPanel(final TripleAFrame frame) {
    return new JMenuItemBuilder(
            I18n.text("game.GameMenu.showPoliticsPanel"),
            Mnemonic.SHOW_POLITICS_PANEL.getMnemonicCode())
        // On Mac, Cmd-W is the standard "close window" shortcut, which we use for "Leave Game".
        .accelerator(SystemProperties.isMac() ? KeyCode.O : KeyCode.W)
        .actionListener(
            () -> {
              final PoliticalStateOverview ui =
                  new PoliticalStateOverview(
                      frame.getGame().getData(), frame.getUiContext(), false);
              final JScrollPane scroll = new JScrollPane(ui);
              scroll.setBorder(BorderFactory.createEmptyBorder());
              final Dimension screenResolution = Toolkit.getDefaultToolkit().getScreenSize();
              // not only do we have a start bar, but we also have the message dialog to account
              // for
              final int availHeight = screenResolution.height - 120;
              // just the scroll bars plus the window sides
              final int availWidth = screenResolution.width - 40;

              scroll.setPreferredSize(
                  new Dimension(
                      Math.min(scroll.getPreferredSize().width, availWidth),
                      Math.min(scroll.getPreferredSize().height, availHeight)));

              JOptionPane.showMessageDialog(
                  frame,
                  scroll,
                  I18n.text("game.GameMenu.politicsPanel"),
                  JOptionPane.PLAIN_MESSAGE);
            })
        .build();
  }

  private static JMenu getNotificationSettings(final TripleAFrame frame) {
    final UiContext uiContext = frame.getUiContext();
    final JCheckBoxMenuItem showEndOfTurnReport =
        new JMenuItemCheckBoxBuilder(I18n.text("game.GameMenu.showEndOfTurnReport"), KeyCode.R)
            .actionListener(uiContext::setShowEndOfTurnReport)
            .build();
    final JCheckBoxMenuItem showTriggeredNotifications =
        new JMenuItemCheckBoxBuilder(
                I18n.text("game.GameMenu.showTriggeredNotifications"), KeyCode.T)
            .actionListener(uiContext::setShowTriggeredNotifications)
            .build();
    final JCheckBoxMenuItem showTriggerChanceSuccessful =
        new JMenuItemCheckBoxBuilder(I18n.text("game.GameMenu.showChanceSuccessful"), KeyCode.S)
            .actionListener(uiContext::setShowTriggerChanceSuccessful)
            .build();
    final JCheckBoxMenuItem showTriggerChanceFailure =
        new JMenuItemCheckBoxBuilder(I18n.text("game.GameMenu.showChanceFailure"), KeyCode.F)
            .actionListener(uiContext::setShowTriggerChanceFailure)
            .build();
    final JMenu notificationMenu =
        new JMenuBuilder(
                I18n.text("game.GameMenu.userNotifications"),
                Mnemonic.USER_NOTIFICATIONS.getMnemonicCode())
            .addMenuItem(showEndOfTurnReport)
            .addMenuItem(showTriggeredNotifications)
            .addMenuItem(showTriggerChanceSuccessful)
            .addMenuItem(showTriggerChanceFailure)
            .build();
    notificationMenu.addMenuListener(
        new MenuListener() {
          @Override
          public void menuSelected(final MenuEvent e) {
            showEndOfTurnReport.setSelected(uiContext.getShowEndOfTurnReport());
            showTriggeredNotifications.setSelected(uiContext.getShowTriggeredNotifications());
            showTriggerChanceSuccessful.setSelected(uiContext.getShowTriggerChanceSuccessful());
            showTriggerChanceFailure.setSelected(uiContext.getShowTriggerChanceFailure());
          }

          @Override
          public void menuDeselected(final MenuEvent e) {}

          @Override
          public void menuCanceled(final MenuEvent e) {}
        });
    return notificationMenu;
  }

  private static JMenuItem addShowDiceStats(final TripleAFrame frame) {
    return new JMenuItemBuilder(
            I18n.text("game.GameMenu.showDiceStats"), Mnemonic.SHOW_DICE_STATS.getMnemonicCode())
        .actionListener(
            () -> {
              IGame game = frame.getGame();
              final IRandomStats randomStats =
                  (IRandomStats)
                      game.getMessengers().getRemote(IRandomStats.RANDOM_STATS_REMOTE_NAME);
              final RandomStatsDetails stats =
                  randomStats.getRandomStats(game.getData().getDiceSides());
              JOptionPane.showMessageDialog(
                  frame,
                  new JScrollPane(RandomStatsPanel.newPanel(stats)),
                  I18n.text("game.GameMenu.randomStats"),
                  JOptionPane.INFORMATION_MESSAGE);
            })
        .build();
  }

  private static JMenuItem addRollDice(final TripleAFrame frame) {
    return new JMenuItemBuilder(
            I18n.text("game.GameMenu.rollDice"), Mnemonic.ROLL_DICE.getMnemonicCode())
        .actionListener(
            () -> {
              IGame game = frame.getGame();
              final IntTextField numberOfText = new IntTextField(0, 100);
              final IntTextField diceSidesText = new IntTextField(1, 200);
              numberOfText.setText(String.valueOf(0));
              diceSidesText.setText(String.valueOf(game.getData().getDiceSides()));
              // Use a local PlainRandomSource: this menu's rolls have no effect on the game and
              // are shown only in a local dialog. Clients (network/bot games) have no
              // game-level random source, so going through game.getRandomSource() would NPE.
              final JPanel panel = new JPanel();
              panel.setLayout(new GridBagLayout());
              panel.add(
                  new JLabel(I18n.text("game.GameMenu.numberOfDice")),
                  new GridBagConstraintsBuilder(0, 0)
                      .anchor(GridBagConstraintsAnchor.WEST)
                      .fill(GridBagConstraintsFill.BOTH)
                      .insets(0, 0, 0, 20)
                      .build());
              panel.add(
                  new JLabel(I18n.text("game.GameMenu.diceSides")),
                  new GridBagConstraintsBuilder(2, 0)
                      .anchor(GridBagConstraintsAnchor.WEST)
                      .fill(GridBagConstraintsFill.BOTH)
                      .insets(0, 20, 0, 10)
                      .build());
              panel.add(
                  numberOfText,
                  new GridBagConstraintsBuilder(0, 1)
                      .anchor(GridBagConstraintsAnchor.WEST)
                      .fill(GridBagConstraintsFill.BOTH)
                      .insets(0, 0, 0, 20)
                      .build());
              panel.add(
                  diceSidesText,
                  new GridBagConstraintsBuilder(2, 1)
                      .anchor(GridBagConstraintsAnchor.WEST)
                      .fill(GridBagConstraintsFill.BOTH)
                      .insets(0, 20, 0, 10)
                      .build());
              JOptionPane.showOptionDialog(
                  frame,
                  panel,
                  I18n.text("game.GameMenu.rollDice"),
                  JOptionPane.YES_NO_OPTION,
                  JOptionPane.INFORMATION_MESSAGE,
                  null,
                  new String[] {"OK"},
                  "OK");
              try {
                final int numberOfDice = Integer.parseInt(numberOfText.getText());
                if (numberOfDice > 0) {
                  final int diceSides = Integer.parseInt(diceSidesText.getText());
                  final int[] dice =
                      new PlainRandomSource()
                          .getRandom(diceSides, numberOfDice, "Rolling Dice, no effect on game.");
                  final JPanel panelDice = new JPanel();
                  final BoxLayout layout = new BoxLayout(panelDice, BoxLayout.Y_AXIS);
                  panelDice.setLayout(layout);
                  final JLabel label = new JLabel(I18n.text("game.GameMenu.rolls"));
                  panelDice.add(label);
                  final StringBuilder diceString = new StringBuilder();
                  for (int i = 0; i < dice.length; i++) {
                    diceString.append((dice[i] + 1)).append((i == dice.length - 1) ? "" : ", ");
                  }
                  final JTextField diceList = new JTextField(diceString.toString());
                  diceList.setEditable(false);
                  panelDice.add(diceList);
                  JOptionPane.showMessageDialog(
                      frame,
                      panelDice,
                      I18n.text("game.GameMenu.diceRolled"),
                      JOptionPane.INFORMATION_MESSAGE);
                }
              } catch (final NumberFormatException ex) {
                // ignore malformed input
              }
            })
        .build();
  }

  private JMenuItem addStatistics(final TripleAFrame frame) {
    return new JMenuItemBuilder(
            I18n.text("game.GameMenu.gameStatistics"), Mnemonic.GAME_STATISTICS.getMnemonicCode())
        .actionListener(
            () ->
                JOptionPane.showMessageDialog(
                    frame,
                    new StatisticsDialog(
                        frame.getGame().getData(), frame.getUiContext().getMapData()),
                    I18n.text("game.GameMenu.gameStatistics"),
                    JOptionPane.INFORMATION_MESSAGE))
        .build();
  }
}
