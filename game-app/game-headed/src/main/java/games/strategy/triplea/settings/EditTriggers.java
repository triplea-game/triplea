package games.strategy.triplea.settings;

import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.text.ParseException;
import javax.swing.JComboBox;
import javax.swing.JFormattedTextField;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.text.JTextComponent;
import lombok.experimental.UtilityClass;

/** Decides when an edit in a Swing control is finished, so that it can be stored. */
@UtilityClass
public class EditTriggers {
  private static final int TYPING_PAUSE_MS = 600;

  /** Runs on each choice, but not while the arrow keys move through the open popup. */
  static void onChoice(final JComboBox<?> comboBox, final Runnable action) {
    comboBox.addActionListener(
        e -> {
          if (!comboBox.isPopupVisible()) {
            action.run();
          }
        });
    comboBox.addPopupMenuListener(
        new PopupMenuListener() {
          @Override
          public void popupMenuWillBecomeInvisible(final PopupMenuEvent e) {
            // later, because the popup still counts as visible here
            SwingUtilities.invokeLater(action);
          }

          @Override
          public void popupMenuWillBecomeVisible(final PopupMenuEvent e) {}

          @Override
          public void popupMenuCanceled(final PopupMenuEvent e) {}
        });
  }

  /** Runs on Enter and when the field loses the focus. */
  public static void onTextEntered(final JTextField field, final Runnable action) {
    field.addActionListener(e -> action.run());
    onFocusLost(field, action);
  }

  private static void onFocusLost(final JTextComponent field, final Runnable action) {
    field.addFocusListener(
        new FocusAdapter() {
          @Override
          public void focusLost(final FocusEvent e) {
            if (!e.isTemporary()) {
              action.run();
            }
          }
        });
  }

  /**
   * Runs on Enter, when the spinner loses the focus, and after a short pause in typing or clicking.
   *
   * @return Runs the action now if it is still waiting for the pause.
   */
  static Runnable onNumberEntered(final JSpinner spinner, final Runnable action) {
    final Runnable takeOverAndRun =
        () -> {
          takeOverTypedNumber(spinner);
          action.run();
        };
    final Timer pause = new Timer(TYPING_PAUSE_MS, e -> takeOverAndRun.run());
    pause.setRepeats(false);
    final Runnable finish =
        () -> {
          if (pause.isRunning()) {
            pause.stop();
            takeOverAndRun.run();
          }
        };
    final JFormattedTextField field = getTextField(spinner);
    spinner.addChangeListener(e -> pause.restart());
    onTextChanged(
        field,
        () -> {
          // On focus loss the spinner puts its last valid value back over a bad one. Only typing
          // counts, or that would wipe the message about the bad value.
          if (field.isFocusOwner()) {
            pause.restart();
          }
        });
    onTextEntered(field, finish);
    return finish;
  }

  /**
   * Makes a valid typed number the spinner's value, so that the spinner goes back to it, and not to
   * an older one, when it drops a bad number later. The caret stays where the player is typing.
   */
  private static void takeOverTypedNumber(final JSpinner spinner) {
    final JFormattedTextField field = getTextField(spinner);
    final int caretFromEnd = field.getDocument().getLength() - field.getCaretPosition();
    try {
      spinner.commitEdit();
      field.setCaretPosition(Math.max(0, field.getDocument().getLength() - caretFromEnd));
    } catch (final ParseException e) {
      // not a valid number; the text stays as typed, and reading it reports the problem
      return;
    }
  }

  static JFormattedTextField getTextField(final JSpinner spinner) {
    return ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField();
  }

  static void onTextChanged(final JTextComponent field, final Runnable action) {
    field
        .getDocument()
        .addDocumentListener(
            new DocumentListener() {
              @Override
              public void insertUpdate(final DocumentEvent e) {
                action.run();
              }

              @Override
              public void removeUpdate(final DocumentEvent e) {
                action.run();
              }

              @Override
              public void changedUpdate(final DocumentEvent e) {}
            });
  }
}
