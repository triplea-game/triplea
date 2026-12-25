package org.triplea.swing;

import java.awt.Toolkit;
import java.util.Optional;
import java.util.function.Consumer;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.KeyStroke;
import javax.swing.event.AncestorEvent;
import javax.swing.event.AncestorListener;
import org.triplea.swing.key.binding.KeyCode;

/**
 * Builds a JMenuCheckBox. This is a menu item with a checkbox next to it. By default the checkbox
 * will be unselected.
 *
 * <p>Example usage:. <code><pre>
 *   JMenu menu = new JMenuBuilder("Menu Text")
 *     .addMenuItem(new JMenuItemCheckboxBuilder("checkbox", 'C')
 *         .selected(true)
 *         .actionListener(selected -> doAction(selected))
 *         .build())
 *     .build();
 * </pre></code>
 */
public class JMenuItemCheckBoxBuilder {
  private final String title;
  private final KeyCode mnemonic;
  private Consumer<Boolean> action;
  private boolean selected;
  private SettingPersistence settingPersistence;
  private KeyCode accelerator;

  /** Sets the title that appears next to the checkbox. */
  public JMenuItemCheckBoxBuilder(final String title, final KeyCode mnemonic) {
    if (title == null || title.isBlank()) {
      throw new IllegalArgumentException("Menu item title cannot be null or blank");
    }
    if (mnemonic == null) {
      throw new IllegalArgumentException("Menu item mnemonic cannot be null");
    }
    this.title = title;
    this.mnemonic = mnemonic;
  }

  /** Constructs a Swing JMenu using current builder values. */
  public JCheckBoxMenuItem build() {
    if (title == null || title.isBlank()) {
      throw new IllegalArgumentException("Menu item title cannot be null or blank");
    }
    if (action == null && settingPersistence == null) {
      throw new IllegalArgumentException(
          "Must provide either an action or a setting persistence to save the checkbox value");
    }

    final var checkBox = new JCheckBoxMenuItem(title);
    checkBox.setMnemonic(mnemonic.getInputEventCode());

    checkBox.setSelected(
        Optional.ofNullable(settingPersistence)
            .map(SettingPersistence::getSetting)
            .orElse(selected));

    if (settingPersistence != null) {
      showStoredValueWhenMenuOpens(checkBox, settingPersistence);
    }
    checkBox.addActionListener(
        e -> {
          if (settingPersistence != null) {
            // not the check box's own state, which is out of date if the setting changed elsewhere
            // and a hotkey triggers this while the menu is closed
            checkBox.setSelected(!settingPersistence.getSetting());
            settingPersistence.saveSetting(checkBox.isSelected());
          }
          Optional.ofNullable(action).ifPresent(a -> a.accept(checkBox.isSelected()));
        });

    Optional.ofNullable(accelerator)
        .map(
            accelerator ->
                KeyStroke.getKeyStroke(
                    accelerator.getInputEventCode(),
                    Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()))
        .ifPresent(checkBox::setAccelerator);
    return checkBox;
  }

  private static void showStoredValueWhenMenuOpens(
      final JCheckBoxMenuItem checkBox, final SettingPersistence settingPersistence) {
    checkBox.addAncestorListener(
        new AncestorListener() {
          @Override
          public void ancestorAdded(final AncestorEvent event) {
            checkBox.setSelected(settingPersistence.getSetting());
          }

          @Override
          public void ancestorRemoved(final AncestorEvent event) {}

          @Override
          public void ancestorMoved(final AncestorEvent event) {}
        });
  }

  public JMenuItemCheckBoxBuilder selected(final boolean selected) {
    this.selected = selected;
    return this;
  }

  public JMenuItemCheckBoxBuilder actionListener(final Consumer<Boolean> actionListener) {
    this.action = actionListener;
    return this;
  }

  /**
   * Binds setting to a persistence object. The persistence object will be used to load the selected
   * value and when selected will be used to save the selected value.
   */
  public JMenuItemCheckBoxBuilder bindSetting(final SettingPersistence settingPersistence) {
    this.settingPersistence = settingPersistence;
    return this;
  }

  /**
   * Sets up an accelerator, or a hotkey for the menu. Typically activated via "control + keyCode".
   */
  public JMenuItemCheckBoxBuilder accelerator(final KeyCode keyCode) {
    this.accelerator = keyCode;
    return this;
  }
}
