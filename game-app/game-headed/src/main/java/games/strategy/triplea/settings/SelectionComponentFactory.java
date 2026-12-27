package games.strategy.triplea.settings;

import static org.triplea.util.Arrays.withSensitiveArray;
import static org.triplea.util.Arrays.withSensitiveArrayAndReturn;

import com.google.common.base.Strings;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.lookandfeel.LookAndFeel;
import games.strategy.engine.framework.lookandfeel.RelationshipColorScheme;
import games.strategy.engine.framework.startup.ui.posted.game.pbem.EmailProviderPreset;
import games.strategy.engine.framework.system.HttpProxy;
import games.strategy.engine.framework.ui.background.BackgroundTaskRunner;
import games.strategy.engine.posted.game.pbf.NodeBbTokenGenerator;
import games.strategy.engine.posted.game.pbf.NodeBbTokenGenerator.TokenInfo;
import games.strategy.triplea.UrlConstants;
import java.awt.Color;
import java.awt.Component;
import java.awt.GridLayout;
import java.net.URI;
import java.nio.file.Path;
import java.text.ParseException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.colorchooser.AbstractColorChooserPanel;
import javax.swing.colorchooser.ColorChooserComponentFactory;
import lombok.extern.slf4j.Slf4j;
import org.triplea.java.ThreadRunner;
import org.triplea.swing.JButtonBuilder;
import org.triplea.swing.JComboBoxBuilder;
import org.triplea.swing.JTextFieldBuilder;
import org.triplea.swing.SwingComponents;
import org.triplea.swing.jpanel.JPanelBuilder;

/**
 * Logic for building UI components that "bind" to ClientSettings. For example, if we have a setting
 * that needs a number, we could create an integer text field with this class. This class takes care
 * of the UI code to ensure we render the proper swing component with validation.
 */
@Slf4j
final class SelectionComponentFactory {
  private static final int DEFAULT_EMAIL_PORT = 465;
  private static final URI PRODUCTION_DICE_SERVER_URI = URI.create(UrlConstants.PROD_DICE_SERVER);

  private SelectionComponentFactory() {}

  static SelectionComponent<JComponent> proxySettings(
      final ClientSetting<HttpProxy.ProxyChoice> proxyChoiceClientSetting,
      final ClientSetting<String> proxyHostClientSetting,
      final ClientSetting<Integer> proxyPortClientSetting) {
    return new EditableComponent() {
      final TrackedSetting<HttpProxy.ProxyChoice> trackedChoice =
          TrackedSetting.of(proxyChoiceClientSetting, SelectionComponentFactory::toDisplayString);
      final TrackedSetting<String> trackedHost =
          TrackedSetting.of(proxyHostClientSetting, Function.identity());
      final TrackedSetting<Integer> trackedPort =
          TrackedSetting.of(
              proxyPortClientSetting,
              port -> I18n.text("settings.SelectionComponentFactory.portValue", port));
      final JRadioButton noneButton = new JRadioButton(toDisplayString(HttpProxy.ProxyChoice.NONE));
      final JRadioButton systemButton =
          new JRadioButton(toDisplayString(HttpProxy.ProxyChoice.USE_SYSTEM_SETTINGS));
      final JRadioButton userButton =
          new JRadioButton(toDisplayString(HttpProxy.ProxyChoice.USE_USER_PREFERENCES));
      final JTextField hostText = new JTextField(20);
      final JTextField portText = new JTextField(6);
      final JPanel radioPanel =
          new JPanelBuilder()
              .boxLayoutVertical()
              .addLeftJustified(noneButton)
              .addLeftJustified(systemButton)
              .addLeftJustified(userButton)
              .addLeftJustified(
                  new JPanelBuilder()
                      .boxLayoutHorizontal()
                      .addHorizontalStrut(getRadioButtonLabelHorizontalOffset())
                      .add(
                          new JPanelBuilder()
                              .boxLayoutHorizontal()
                              .addLeftJustified(
                                  new JLabel(
                                      I18n.text("settings.SelectionComponentFactory.proxy.host")))
                              .addLeftJustified(hostText)
                              .build())
                      .build())
              .addLeftJustified(
                  new JPanelBuilder()
                      .boxLayoutHorizontal()
                      .addHorizontalStrut(getRadioButtonLabelHorizontalOffset())
                      .add(
                          new JPanelBuilder()
                              .boxLayoutHorizontal()
                              .addLeftJustified(
                                  new JLabel(
                                      I18n.text("settings.SelectionComponentFactory.proxy.port")))
                              .addLeftJustified(portText)
                              .build())
                      .build())
              .build();

      {
        SwingComponents.assignToButtonGroup(noneButton, systemButton, userButton);
        reset();
        noneButton.addActionListener(e -> choose());
        userButton.addActionListener(e -> choose());
        systemButton.addActionListener(
            e -> {
              choose();
              // looks up the host and port, so it has to follow the edit that clears them
              HttpProxy.updateSystemProxy();
            });
        EditTriggers.onTextEntered(hostText, () -> publish(readEdit()));
        EditTriggers.onTextEntered(portText, () -> publish(readEdit()));
      }

      private void choose() {
        enableUserSettings();
        publish(readEdit());
      }

      private void enableUserSettings() {
        final boolean enabled = userButton.isSelected();
        hostText.setEnabled(enabled);
        portText.setEnabled(enabled);
        if (!enabled) {
          hostText.setText("");
          portText.setText("");
        }
      }

      @Override
      public JComponent getUiComponent() {
        return radioPanel;
      }

      /**
       * Only the choice: host and port also change by themselves when the system's proxy is used.
       */
      @Override
      public Collection<GameSetting<?>> getSettings() {
        return List.of(proxyChoiceClientSetting);
      }

      @Override
      public boolean isWide() {
        return true;
      }

      private SettingEdit readEdit() {
        if (!userButton.isSelected()) {
          return SettingEdit.of(
              trackedChoice.enter(
                  noneButton.isSelected()
                      ? HttpProxy.ProxyChoice.NONE
                      : HttpProxy.ProxyChoice.USE_SYSTEM_SETTINGS),
              trackedHost.enter(null),
              trackedPort.enter(null));
        }
        final String host = hostText.getText().trim();
        final Optional<Integer> port = parsePort(portText.getText().trim());
        if (host.isEmpty()) {
          return SettingEdit.notSaved(
              I18n.text("settings.SelectionComponentFactory.proxy.hostError"));
        }
        if (port.isEmpty()) {
          return SettingEdit.notSaved(
              I18n.text("settings.SelectionComponentFactory.proxy.portError"));
        }
        return SettingEdit.of(
            trackedChoice.enter(HttpProxy.ProxyChoice.USE_USER_PREFERENCES),
            trackedHost.enter(host),
            trackedPort.enter(port.get()));
      }

      private Optional<Integer> parsePort(final String encodedPort) {
        try {
          final int port = Integer.parseInt(encodedPort);
          return (port > 0) ? Optional.of(port) : Optional.empty();
        } catch (final NumberFormatException e) {
          return Optional.empty();
        }
      }

      @Override
      public void finishEdit() {
        // the system's host and port are stored, but not in the text fields
        if (userButton.isSelected()) {
          publish(readEdit());
        }
      }

      @Override
      public void resetToDefault() {
        show(
            proxyChoiceClientSetting.getDefaultValue().orElse(HttpProxy.ProxyChoice.NONE),
            proxyHostClientSetting.getDefaultValue(),
            proxyPortClientSetting.getDefaultValue());
        publish(readEdit());
      }

      @Override
      public void reset() {
        show(
            proxyChoiceClientSetting.getValueOrThrow(),
            proxyHostClientSetting.getValue(),
            proxyPortClientSetting.getValue());
      }

      private void show(
          final HttpProxy.ProxyChoice choice,
          final Optional<String> host,
          final Optional<Integer> port) {
        hostText.setText(host.orElse(""));
        portText.setText(port.map(Object::toString).orElse(""));
        noneButton.setSelected(choice == HttpProxy.ProxyChoice.NONE);
        systemButton.setSelected(choice == HttpProxy.ProxyChoice.USE_SYSTEM_SETTINGS);
        userButton.setSelected(choice == HttpProxy.ProxyChoice.USE_USER_PREFERENCES);
        enableUserSettings();
      }
    };
  }

  private static String toDisplayString(final HttpProxy.ProxyChoice proxyChoice) {
    return switch (proxyChoice) {
      case NONE -> I18n.text("settings.SelectionComponentFactory.proxy.none");
      case USE_SYSTEM_SETTINGS -> I18n.text("settings.SelectionComponentFactory.proxy.system");
      case USE_USER_PREFERENCES -> I18n.text("settings.SelectionComponentFactory.proxy.user");
    };
  }

  private static String toDisplayString(final String title, final boolean on) {
    return on
        ? I18n.text("settings.SelectionComponentFactory.toggle.namedOn", title)
        : I18n.text("settings.SelectionComponentFactory.toggle.namedOff", title);
  }

  private static int getRadioButtonLabelHorizontalOffset() {
    final JRadioButton radioButton = new JRadioButton("\u200B"); // zero-width space
    return radioButton.getPreferredSize().width - radioButton.getInsets().right;
  }

  /**
   * Text field that only accepts numbers between a certain range.
   *
   * @param unit What the number counts, or blank.
   */
  static SelectionComponent<JComponent> intValueRange(
      final GameSetting<Integer> setting, final int lo, final int hi, final String unit) {
    return new EditableComponent() {
      private final TrackedSetting<Integer> tracked =
          TrackedSetting.of(setting, number -> (number + " " + unit).trim().replace(" %", "%"));
      private final JSpinner spinner =
          new JSpinner(new SpinnerNumberModel(storedNumberInRange(), lo, hi, 1));
      private final JComponent component =
          unit.isBlank()
              ? spinner
              : new JPanelBuilder()
                  .boxLayoutHorizontal()
                  .add(spinner)
                  .addHorizontalStrut(6)
                  .add(new JLabel(unit))
                  .build();
      private final Runnable finishEdit =
          EditTriggers.onNumberEntered(spinner, () -> publish(readEdit()));

      @Override
      public JComponent getUiComponent() {
        return component;
      }

      @Override
      public Collection<GameSetting<?>> getSettings() {
        return List.of(setting);
      }

      private SettingEdit readEdit() {
        return readTypedNumber(spinner)
            .map(number -> SettingEdit.of(tracked.enter(number)))
            .orElseGet(
                () ->
                    SettingEdit.notSaved(
                        I18n.text("settings.SelectionComponentFactory.number.rangeError", lo, hi)));
      }

      @Override
      public void finishEdit() {
        finishEdit.run();
      }

      @Override
      public void resetToDefault() {
        spinner.setValue(setting.getDefaultValue().orElseThrow());
        publish(readEdit());
      }

      @Override
      public void reset() {
        spinner.setValue(storedNumberInRange());
      }

      /** A number that an older version stored can be out of range. */
      private int storedNumberInRange() {
        return Math.clamp(setting.getValueOrThrow(), lo, hi);
      }
    };
  }

  /**
   * The number in the spinner's text field, or empty if it isn't valid. Unlike {@link
   * JSpinner#getValue()} this sees typing that the spinner has not taken over yet, and reading it
   * leaves the text and the caret alone.
   */
  private static Optional<Integer> readTypedNumber(final JSpinner spinner) {
    final JFormattedTextField field = EditTriggers.getTextField(spinner);
    try {
      return Optional.of(((Number) field.getFormatter().stringToValue(field.getText())).intValue());
    } catch (final ParseException e) {
      return Optional.empty();
    }
  }

  /** An on/off switch. */
  static SelectionComponent<JComponent> toggle(final GameSetting<Boolean> setting) {
    final JCheckBox checkBox = new JCheckBox();
    checkBox.setIcon(new SwitchIcon());
    return toggle(
        setting,
        checkBox,
        value ->
            value
                ? I18n.text("settings.SelectionComponentFactory.toggle.on")
                : I18n.text("settings.SelectionComponentFactory.toggle.off"));
  }

  private static SelectionComponent<JComponent> toggle(
      final GameSetting<Boolean> setting,
      final JCheckBox checkBox,
      final Function<Boolean, String> display) {
    return new EditableComponent() {
      private final TrackedSetting<Boolean> tracked = TrackedSetting.of(setting, display);

      {
        reset();
        checkBox.addActionListener(e -> publish(readEdit()));
      }

      @Override
      public JComponent getUiComponent() {
        return checkBox;
      }

      @Override
      public Collection<GameSetting<?>> getSettings() {
        return List.of(setting);
      }

      private SettingEdit readEdit() {
        return SettingEdit.of(tracked.enter(checkBox.isSelected()));
      }

      @Override
      public void resetToDefault() {
        checkBox.setSelected(setting.getDefaultValue().orElse(false));
        publish(readEdit());
      }

      @Override
      public void reset() {
        checkBox.setSelected(setting.getValueOrThrow());
      }
    };
  }

  /** One check box per setting, with buttons to turn them all on or off. */
  static SelectionComponent<JComponent> toggles(
      final Map<String, ? extends GameSetting<Boolean>> settingsByTitle) {
    final Map<JCheckBox, SelectionComponent<JComponent>> toggles = new LinkedHashMap<>();
    settingsByTitle.forEach(
        (title, setting) -> {
          final JCheckBox checkBox = new JCheckBox(title);
          toggles.put(checkBox, toggle(setting, checkBox, value -> toDisplayString(title, value)));
        });
    final JPanel checkBoxes = new JPanel(new GridLayout(0, 2, 15, 3));
    toggles.keySet().forEach(checkBoxes::add);
    final JPanel panel =
        new JPanelBuilder()
            .boxLayoutVertical()
            .addLeftJustified(
                new JPanelBuilder()
                    .boxLayoutHorizontal()
                    .add(
                        newSelectAllButton(
                            I18n.text("settings.SelectionComponentFactory.toggles.all"),
                            toggles.keySet(),
                            true))
                    .addHorizontalStrut(5)
                    .add(
                        newSelectAllButton(
                            I18n.text("settings.SelectionComponentFactory.toggles.none"),
                            toggles.keySet(),
                            false))
                    .build())
            .addVerticalStrut(5)
            .addLeftJustified(checkBoxes)
            .build();
    return combine(panel, List.copyOf(toggles.values()));
  }

  private static JButton newSelectAllButton(
      final String title, final Collection<JCheckBox> checkBoxes, final boolean select) {
    return new JButtonBuilder()
        .title(title)
        .actionListener(
            () ->
                checkBoxes.stream()
                    .filter(checkBox -> checkBox.isSelected() != select)
                    // without the pause that shows the click, which adds up to seconds
                    .forEach(checkBox -> checkBox.doClick(0)))
        .build();
  }

  private static SelectionComponent<JComponent> selectFile(
      final GameSetting<Path> clientSetting,
      final SwingComponents.FolderSelectionMode folderSelectionMode) {
    return new EditableComponent() {
      final TrackedSetting<Path> tracked =
          TrackedSetting.of(
              clientSetting, path -> SelectionComponentUiUtils.toString(Optional.of(path)));
      final JTextField field =
          new JTextField(SelectionComponentUiUtils.toString(clientSetting.getValue()), 35);
      final JButton button =
          new JButtonBuilder()
              .title(I18n.text("settings.SelectionComponentFactory.file.select"))
              .actionListener(
                  () -> {
                    final String currentValue = field.getText();
                    final Optional<Path> selected =
                        currentValue.isEmpty()
                            ? SwingComponents.showJFileChooser(folderSelectionMode)
                            : SwingComponents.showJFileChooser(
                                folderSelectionMode, Path.of(currentValue));
                    selected.ifPresent(
                        file -> {
                          field.setText(file.toAbsolutePath().toString());
                          publish(readEdit());
                        });
                  })
              .build();
      final JPanel panel =
          new JPanelBuilder()
              .boxLayoutHorizontal()
              .add(field)
              .addHorizontalStrut(5)
              .add(button)
              .build();

      {
        field.setEditable(false);
      }

      @Override
      public JComponent getUiComponent() {
        return panel;
      }

      @Override
      public Collection<GameSetting<?>> getSettings() {
        return List.of(clientSetting);
      }

      @Override
      public boolean isWide() {
        return true;
      }

      private SettingEdit readEdit() {
        final String value = field.getText();
        return SettingEdit.of(tracked.enter(value.isEmpty() ? null : Path.of(value)));
      }

      @Override
      public void resetToDefault() {
        field.setText(SelectionComponentUiUtils.toString(clientSetting.getDefaultValue()));
        publish(readEdit());
      }

      @Override
      public void reset() {
        field.setText(SelectionComponentUiUtils.toString(clientSetting.getValue()));
      }
    };
  }

  /** Folder selection prompt. */
  static SelectionComponent<JComponent> folderPath(final ClientSetting<Path> clientSetting) {
    return selectFile(clientSetting, SwingComponents.FolderSelectionMode.DIRECTORIES);
  }

  static <T, E> SelectionComponent<JComponent> selectionBox(
      final ClientSetting<T> clientSetting,
      final Class<E> comboBoxItemType,
      final Collection<E> comboBoxItems,
      final Function<T, Optional<E>> convertSettingValueToComboBoxItem,
      final Function<E, T> convertComboBoxItemToSettingValue,
      final Function<E, ?> convertComboBoxItemToDisplayValue) {
    return selectionBox(
        clientSetting,
        comboBoxItemType,
        comboBoxItems,
        convertSettingValueToComboBoxItem,
        convertComboBoxItemToSettingValue,
        convertComboBoxItemToDisplayValue,
        item -> {});
  }

  /**
   * {@code onSelect} gets the initial item and every later one, including resets; the item can be
   * null.
   */
  static <T, E> SelectionComponent<JComponent> selectionBox(
      final ClientSetting<T> clientSetting,
      final Class<E> comboBoxItemType,
      final Collection<E> comboBoxItems,
      final Function<T, Optional<E>> convertSettingValueToComboBoxItem,
      final Function<E, T> convertComboBoxItemToSettingValue,
      final Function<E, ?> convertComboBoxItemToDisplayValue,
      final Consumer<E> onSelect) {
    return new EditableComponent() {
      private final TrackedSetting<T> tracked =
          TrackedSetting.of(
              clientSetting,
              value ->
                  convertSettingValueToComboBoxItem
                      .apply(value)
                      .map(convertComboBoxItemToDisplayValue)
                      .map(Object::toString)
                      .orElseGet(value::toString));
      private final JComboBox<E> comboBox = newComboBox();

      {
        EditTriggers.onChoice(comboBox, () -> publish(readEdit()));
      }

      private JComboBox<E> newComboBox() {
        final JComboBox<E> comboBox = new JComboBox<>();
        comboBoxItems.forEach(comboBox::addItem);
        comboBox.addActionListener(
            e -> onSelect.accept(comboBoxItemType.cast(comboBox.getSelectedItem())));
        setComboBoxSelectedItem(comboBox, clientSetting::getValue);
        comboBox.setRenderer(
            new DefaultListCellRenderer() {
              private static final long serialVersionUID = -3094995494539073655L;

              @Override
              public Component getListCellRendererComponent(
                  final JList<?> list,
                  final @Nullable Object value,
                  final int index,
                  final boolean isSelected,
                  final boolean cellHasFocus) {
                return super.getListCellRendererComponent(
                    list,
                    Optional.ofNullable(value)
                        .map(comboBoxItemType::cast)
                        .map(convertComboBoxItemToDisplayValue)
                        .orElse(null),
                    index,
                    isSelected,
                    cellHasFocus);
              }
            });
        return comboBox;
      }

      private void setComboBoxSelectedItem(
          final JComboBox<E> comboBox, final Supplier<Optional<T>> settingValueSupplier) {
        comboBox.setSelectedItem(
            settingValueSupplier.get().flatMap(convertSettingValueToComboBoxItem).orElse(null));
      }

      @Override
      public JComponent getUiComponent() {
        return comboBox;
      }

      @Override
      public Collection<GameSetting<?>> getSettings() {
        return List.of(clientSetting);
      }

      private SettingEdit readEdit() {
        final @Nullable T value =
            Optional.ofNullable(comboBox.getSelectedItem())
                .map(comboBoxItemType::cast)
                .map(convertComboBoxItemToSettingValue)
                .orElse(null);
        return SettingEdit.of(tracked.enter(value));
      }

      @Override
      public void resetToDefault() {
        setComboBoxSelectedItem(comboBox, clientSetting::getDefaultValue);
        publish(readEdit());
      }

      @Override
      public void reset() {
        setComboBoxSelectedItem(comboBox, clientSetting::getValue);
      }
    };
  }

  /** Adds a line to the row's status that shows once an edit is stored. */
  static SelectionComponent<JComponent> withNote(
      final SelectionComponent<JComponent> component, final String note) {
    return new EditableComponent() {
      {
        component.setEditListener(edit -> publish(edit.withNote(note)));
      }

      @Override
      public JComponent getUiComponent() {
        return component.getUiComponent();
      }

      @Override
      public Collection<GameSetting<?>> getSettings() {
        return component.getSettings();
      }

      @Override
      public boolean isWide() {
        return component.isWide();
      }

      @Override
      public void finishEdit() {
        component.finishEdit();
      }

      @Override
      public void resetToDefault() {
        component.resetToDefault();
      }

      @Override
      public void reset() {
        component.reset();
      }
    };
  }

  /**
   * Color scheme box; while it shows the custom scheme, one button per relationship below it shows
   * that color and opens a color chooser when clicked.
   */
  static SelectionComponent<JComponent> relationshipColors(
      final ClientSetting<RelationshipColorScheme> schemeSetting,
      final ClientSetting<Integer> warColor,
      final ClientSetting<Integer> alliedColor,
      final ClientSetting<Integer> neutralColor) {
    final SelectionComponent<JComponent> war =
        colorButton(
            I18n.text("settings.SelectionComponentFactory.relationshipColors.war"), warColor);
    final SelectionComponent<JComponent> allied =
        colorButton(
            I18n.text("settings.SelectionComponentFactory.relationshipColors.allied"), alliedColor);
    final SelectionComponent<JComponent> neutral =
        colorButton(
            I18n.text("settings.SelectionComponentFactory.relationshipColors.neutral"),
            neutralColor);
    final JPanel buttonPanel =
        new JPanelBuilder()
            .add(war.getUiComponent())
            .add(allied.getUiComponent())
            .add(neutral.getUiComponent())
            .build();
    final SelectionComponent<JComponent> schemeBox =
        selectionBox(
            schemeSetting,
            RelationshipColorScheme.class,
            List.of(RelationshipColorScheme.values()),
            Optional::of,
            Function.identity(),
            RelationshipColorScheme::getDisplayName,
            scheme -> buttonPanel.setVisible(scheme == RelationshipColorScheme.CUSTOM));
    final JPanel panel =
        new JPanelBuilder()
            .boxLayoutVertical()
            .addLeftJustified(schemeBox.getUiComponent())
            .addLeftJustified(buttonPanel)
            .build();
    return combine(panel, List.of(schemeBox, war, allied, neutral));
  }

  /** One button per color that shows the color and opens a color chooser when clicked. */
  static SelectionComponent<JComponent> colorButtons(
      final Map<String, GameSetting<Integer>> colorsByTitle) {
    final List<SelectionComponent<JComponent>> buttons =
        colorsByTitle.entrySet().stream()
            .map(entry -> colorButton(entry.getKey(), entry.getValue()))
            .toList();
    final JPanel panel = new JPanel(new GridLayout(0, 3, 5, 5));
    buttons.forEach(button -> panel.add(button.getUiComponent()));
    return combine(panel, buttons);
  }

  /** Several components that share a row, and with it one status and one Undo. */
  private static SelectionComponent<JComponent> combine(
      final JComponent panel, final List<SelectionComponent<JComponent>> parts) {
    return new EditableComponent() {
      // the last edit of each part, so that the row's status and Undo cover all of them
      private final Map<SelectionComponent<JComponent>, SettingEdit> edits = new LinkedHashMap<>();

      {
        parts.forEach(
            part ->
                part.setEditListener(
                    edit -> {
                      edits.put(part, edit);
                      publish(SettingEdit.combine(edits.values()));
                    }));
      }

      @Override
      public JComponent getUiComponent() {
        return panel;
      }

      @Override
      public Collection<GameSetting<?>> getSettings() {
        return parts.stream().<GameSetting<?>>flatMap(part -> part.getSettings().stream()).toList();
      }

      @Override
      public boolean isWide() {
        return true;
      }

      @Override
      public void resetToDefault() {
        parts.forEach(SelectionComponent::resetToDefault);
      }

      @Override
      public void reset() {
        edits.clear();
        parts.forEach(SelectionComponent::reset);
      }
    };
  }

  private static SelectionComponent<JComponent> colorButton(
      final String title, final GameSetting<Integer> colorSetting) {
    return new EditableComponent() {
      private final TrackedSetting<Integer> tracked =
          TrackedSetting.of(
              colorSetting, rgb -> title + " " + LookAndFeel.convertColorToHex(new Color(rgb)));
      private Color color = new Color(colorSetting.getValueOrThrow());
      private final JButton button =
          new JButtonBuilder().title(badge(title, color)).actionListener(this::chooseColor).build();

      private void chooseColor() {
        final JColorChooser chooser = new JColorChooser(color);
        // index 0 is the swatches, 1 the HSV square; HSL, RGB and CMYK only add tabs
        final AbstractColorChooserPanel[] panels =
            ColorChooserComponentFactory.getDefaultChooserPanels();
        // the game draws custom colors opaque
        panels[1].setColorTransparencySelectionEnabled(false);
        chooser.setChooserPanels(new AbstractColorChooserPanel[] {panels[0], panels[1]});
        chooser.setPreviewPanel(newColorPreview(title, chooser));
        final JDialog dialog =
            JColorChooser.createDialog(
                button,
                I18n.text(
                    "settings.SelectionComponentFactory.relationshipColors.chooserTitle", title),
                true,
                chooser,
                e -> {
                  showColor(chooser.getColor());
                  publish(readEdit());
                },
                null);
        dialog.setVisible(true);
        dialog.dispose();
      }

      private void showColor(final Color newColor) {
        color = newColor;
        button.setText(badge(title, newColor));
      }

      @Override
      public JComponent getUiComponent() {
        return button;
      }

      @Override
      public Collection<GameSetting<?>> getSettings() {
        return List.of(colorSetting);
      }

      private SettingEdit readEdit() {
        return SettingEdit.of(tracked.enter(color.getRGB()));
      }

      @Override
      public void resetToDefault() {
        colorSetting.getDefaultValue().map(Color::new).ifPresent(this::showColor);
        publish(readEdit());
      }

      @Override
      public void reset() {
        showColor(new Color(colorSetting.getValueOrThrow()));
      }
    };
  }

  /** The badge on the chosen color, and a hex field that also takes a typed color. */
  private static JComponent newColorPreview(final String title, final JColorChooser chooser) {
    final JLabel preview = new JLabel(badge(title, chooser.getColor()));
    final JTextField hexField =
        new JTextFieldBuilder()
            .columns(7)
            .maxLength(7)
            .text(LookAndFeel.convertColorToHex(chooser.getColor()))
            // the text listener runs on a timer thread, the chooser belongs to the EDT
            .textListener(
                text ->
                    SwingUtilities.invokeLater(
                        () -> LookAndFeel.parseHexColor(text).ifPresent(chooser::setColor)))
            .build();
    chooser
        .getSelectionModel()
        .addChangeListener(
            e -> {
              preview.setText(badge(title, chooser.getColor()));
              // keep what the player is typing if it already is this color
              if (!LookAndFeel.parseHexColor(hexField.getText())
                  .equals(Optional.of(chooser.getColor()))) {
                hexField.setText(LookAndFeel.convertColorToHex(chooser.getColor()));
              }
            });
    return new JPanelBuilder()
        .add(preview)
        .addLabel(I18n.text("settings.SelectionComponentFactory.relationshipColors.hex"))
        .add(hexField)
        .build();
  }

  // the same badge the status bar draws, so the button previews the in-game look
  private static String badge(final String title, final Color color) {
    return String.format(
        "<html><span style='background-color:%s;color:%s'>&nbsp;%s&nbsp;</span></html>",
        LookAndFeel.convertColorToHex(color),
        LookAndFeel.convertColorToHex(LookAndFeel.getContrastingTextColor(color)),
        title);
  }

  static SelectionComponent<JComponent> diceRollerOverrideSelection() {
    return new EditableComponent() {
      private final TrackedSetting<URI> tracked =
          TrackedSetting.of(ClientSetting.diceRollerUri, URI::toString);
      private final JTextField uriField = new JTextFieldBuilder().build();
      private final JRadioButton production =
          new JRadioButton(I18n.text("settings.SelectionComponentFactory.dice.production"));
      private final JRadioButton custom =
          new JRadioButton(I18n.text("settings.SelectionComponentFactory.dice.custom"));
      private final JPanel selectionPanel =
          new JPanelBuilder()
              .boxLayoutVertical()
              .add(new JPanelBuilder().add(production).add(custom).build())
              .add(uriField)
              .build();

      {
        SwingComponents.assignToButtonGroup(production, custom);
        reset();
        production.addActionListener(e -> choose(""));
        custom.addActionListener(e -> choose(uriField.getText()));
        EditTriggers.onTextEntered(uriField, () -> publish(readEdit()));
      }

      private void choose(final String uri) {
        uriField.setText(uri);
        uriField.setEnabled(custom.isSelected());
        publish(readEdit());
      }

      @Override
      public JComponent getUiComponent() {
        return selectionPanel;
      }

      @Override
      public Collection<GameSetting<?>> getSettings() {
        return List.of(ClientSetting.diceRollerUri);
      }

      @Override
      public boolean isWide() {
        return true;
      }

      private SettingEdit readEdit() {
        if (production.isSelected()) {
          return SettingEdit.of(tracked.enter(PRODUCTION_DICE_SERVER_URI));
        }
        return SelectionComponentUiUtils.parseAbsoluteUri(uriField.getText())
            .map(uri -> SettingEdit.of(tracked.enter(uri)))
            .orElseGet(
                () ->
                    SettingEdit.notSaved(
                        I18n.text("settings.SelectionComponentFactory.dice.addressError")));
      }

      @Override
      public void finishEdit() {
        publish(readEdit());
      }

      @Override
      public void resetToDefault() {
        show(PRODUCTION_DICE_SERVER_URI);
        publish(readEdit());
      }

      @Override
      public void reset() {
        show(ClientSetting.diceRollerUri.getValueOrThrow());
      }

      private void show(final URI uri) {
        final boolean isProduction = uri.equals(PRODUCTION_DICE_SERVER_URI);
        production.setSelected(isProduction);
        custom.setSelected(!isProduction);
        uriField.setEnabled(!isProduction);
        uriField.setText(isProduction ? "" : uri.toString());
      }
    };
  }

  /**
   * Returns an unscrubbable string containing sensitive data. Use only when absolutely required.
   */
  private static String credentialToString(final Supplier<Optional<char[]>> credentialSupplier) {
    return withSensitiveArrayAndReturn(
        () -> credentialSupplier.get().orElseGet(() -> new char[0]), String::new);
  }

  static SelectionComponent<JComponent> emailSettings(
      final ClientSetting<String> hostSetting,
      final ClientSetting<Integer> portSetting,
      final ClientSetting<Boolean> tlsSetting,
      final ClientSetting<char[]> usernameSetting,
      final ClientSetting<char[]> passwordSetting) {
    return new EditableComponent() {
      private final TrackedSetting<String> trackedProvider =
          TrackedSetting.hidden(ClientSetting.emailProvider);
      private final TrackedSetting<String> trackedHost =
          TrackedSetting.of(hostSetting, Function.identity());
      private final TrackedSetting<Integer> trackedPort =
          TrackedSetting.of(
              portSetting, port -> I18n.text("settings.SelectionComponentFactory.portValue", port));
      private final TrackedSetting<Boolean> trackedTls =
          TrackedSetting.of(tlsSetting, tls -> toDisplayString("SSL/TLS", tls));
      private final TrackedSetting<char[]> trackedUsername = TrackedSetting.hidden(usernameSetting);
      private final TrackedSetting<char[]> trackedPassword = TrackedSetting.hidden(passwordSetting);

      private @Nullable String provider = ClientSetting.emailProvider.getValue().orElse(null);

      private final List<EmailProviderPreset> knownProviders =
          List.of(EmailProviderPreset.GMAIL, EmailProviderPreset.HOTMAIL);

      private final JTextField serverField = new JTextField(hostSetting.getValue().orElse(""), 20);

      private final JSpinner portSpinner =
          new JSpinner(
              new SpinnerNumberModel(
                  (int) portSetting.getValue().orElse(DEFAULT_EMAIL_PORT), 0, 65_535, 1));

      private final JCheckBox tlsCheckBox =
          new JCheckBox("SSL/TLS", tlsSetting.getValue().orElse(true));

      private final JTextField usernameField =
          new JTextField(credentialToString(usernameSetting::getValue), 20);

      private final JPasswordField passwordField =
          new JPasswordField(credentialToString(passwordSetting::getValue), 20);

      private final JPanel panel =
          new JPanelBuilder()
              .boxLayoutVertical()
              .addLeftJustified(
                  new JLabel(I18n.text("settings.SelectionComponentFactory.email.server")))
              .addLeftJustified(serverField)
              .addLeftJustified(
                  new JLabel(I18n.text("settings.SelectionComponentFactory.email.port")))
              .addLeftJustified(
                  new JPanelBuilder()
                      .boxLayoutHorizontal()
                      .addLeftJustified(portSpinner)
                      .addLeftJustified(tlsCheckBox)
                      .build())
              .addVerticalStrut(5)
              .addLeftJustified(
                  new JButtonBuilder()
                      .title(I18n.text("settings.SelectionComponentFactory.email.presets"))
                      .actionListener(
                          () -> {
                            final List<String> selections =
                                knownProviders.stream()
                                    .map(EmailProviderPreset::getName)
                                    .collect(Collectors.toList());
                            final JComboBox<String> comboBox =
                                JComboBoxBuilder.builder().items(selections).build();
                            if (JOptionPane.showConfirmDialog(
                                    this.panel.getParent(),
                                    new JPanelBuilder().add(comboBox).build(),
                                    I18n.text(
                                        "settings.SelectionComponentFactory.email.selectPreset"),
                                    JOptionPane.OK_CANCEL_OPTION)
                                == JOptionPane.OK_OPTION) {

                              EmailProviderPreset.lookupByName((String) comboBox.getSelectedItem())
                                  .ifPresent(
                                      preset -> {
                                        provider = preset.getName();
                                        serverField.setText(preset.getServer());
                                        portSpinner.setValue(preset.getPort());
                                        tlsCheckBox.setSelected(preset.isUseTlsByDefault());
                                        checkForUnsaved();
                                      });
                            }
                          })
                      .build())
              .addLeftJustified(new JLabel(I18n.text("common.username")))
              .addLeftJustified(usernameField)
              .addLeftJustified(
                  new JLabel(I18n.text("settings.SelectionComponentFactory.email.password")))
              .addLeftJustified(passwordField)
              .addVerticalStrut(5)
              .addLeftJustified(
                  new JButtonBuilder()
                      .title(I18n.text("settings.SelectionComponentFactory.email.save"))
                      .actionListener(this::saveCredentials)
                      .build())
              .build();

      {
        EditTriggers.onTextChanged(serverField, this::checkForUnsaved);
        EditTriggers.onTextChanged(EditTriggers.getTextField(portSpinner), this::checkForUnsaved);
        tlsCheckBox.addActionListener(e -> checkForUnsaved());
        EditTriggers.onTextChanged(usernameField, this::checkForUnsaved);
        EditTriggers.onTextChanged(passwordField, this::checkForUnsaved);
      }

      @Override
      public JComponent getUiComponent() {
        return panel;
      }

      @Override
      public Collection<GameSetting<?>> getSettings() {
        return List.of(
            ClientSetting.emailProvider,
            hostSetting,
            portSetting,
            tlsSetting,
            usernameSetting,
            passwordSetting);
      }

      @Override
      public boolean isWide() {
        return true;
      }

      private void saveCredentials() {
        withSensitiveArray(passwordField::getPassword, password -> publish(readEdit(password)));
      }

      private void checkForUnsaved() {
        withSensitiveArray(
            passwordField::getPassword,
            password -> {
              final SettingEdit edit = readEdit(password);
              publish(
                  edit.hasChanges()
                      ? SettingEdit.notSaved(
                          I18n.text("settings.SelectionComponentFactory.email.unsaved"))
                      : edit);
            });
      }

      private SettingEdit readEdit(final char[] password) {
        final Optional<Integer> port = readTypedNumber(portSpinner);
        if (port.isEmpty()) {
          return SettingEdit.notSaved(
              I18n.text("settings.SelectionComponentFactory.email.portError"));
        }
        final String username = usernameField.getText();
        return SettingEdit.of(
            trackedProvider.enter(provider),
            trackedHost.enter(Strings.emptyToNull(serverField.getText())),
            trackedPort.enter(isUntouched(port.get()) ? null : port.get()),
            trackedTls.enter(tlsCheckBox.isSelected()),
            trackedUsername.enter(username.isEmpty() ? null : username.toCharArray()),
            trackedPassword.enter((password.length == 0) ? null : password));
      }

      /** Whether the field only suggests the usual port, because no server was ever set up. */
      private boolean isUntouched(final int port) {
        return port == DEFAULT_EMAIL_PORT
            && !portSetting.isSet()
            && serverField.getText().isEmpty();
      }

      /** Fills in the defaults; like any edit of the credentials they wait for the Save button. */
      @Override
      public void resetToDefault() {
        provider = ClientSetting.emailProvider.getDefaultValue().orElse(null);
        serverField.setText(hostSetting.getDefaultValue().orElse(""));
        portSpinner.setValue(portSetting.getDefaultValue().orElse(DEFAULT_EMAIL_PORT));
        tlsCheckBox.setSelected(tlsSetting.getDefaultValue().orElse(true));
        usernameField.setText(credentialToString(usernameSetting::getDefaultValue));
        passwordField.setText(credentialToString(passwordSetting::getDefaultValue));
        checkForUnsaved();
      }

      @Override
      public void reset() {
        provider = ClientSetting.emailProvider.getValue().orElse(null);
        serverField.setText(hostSetting.getValue().orElse(""));
        portSpinner.setValue(portSetting.getValue().orElse(DEFAULT_EMAIL_PORT));
        tlsCheckBox.setSelected(tlsSetting.getValue().orElse(true));
        usernameField.setText(credentialToString(usernameSetting::getValue));
        passwordField.setText(credentialToString(passwordSetting::getValue));
      }
    };
  }

  /**
   * Creates UI Controls to fetch a login token and safely store it in the ClientSettings.
   *
   * @param uidSetting The uid setting used to potentially revoke old tokens
   * @param usernameSetting The setting that stores the username being displayed to the user
   * @param tokenSetting The setting that stores the actual token.
   * @return A SelectionComponent that allows users to easily store their token.
   */
  static SelectionComponent<JComponent> forumPosterSettings(
      final String forumUrl,
      final ClientSetting<Integer> uidSetting,
      final ClientSetting<char[]> usernameSetting,
      final ClientSetting<char[]> tokenSetting) {
    return new EditableComponent() {
      private final TrackedSetting<Integer> trackedUid = TrackedSetting.hidden(uidSetting);
      private final TrackedSetting<char[]> trackedUsername = TrackedSetting.hidden(usernameSetting);
      private final TrackedSetting<char[]> trackedToken = TrackedSetting.hidden(tokenSetting);

      private final JTextField usernameField =
          new JTextFieldBuilder()
              .columns(20)
              .text(credentialToString(usernameSetting::getValue))
              .build();
      private final JPasswordField passwordField = new JPasswordField(20);
      private final JTextField otpField = new JTextField(20);
      private final JButton signOutButton =
          new JButtonBuilder()
              .title(I18n.text("settings.SelectionComponentFactory.forum.signOut"))
              .actionListener(this::signOut)
              .build();

      private final JPanel mainPanel =
          new JPanelBuilder()
              .boxLayoutVertical()
              .addLeftJustified(new JLabel(I18n.text("common.username.Lbl")))
              .addLeftJustified(usernameField)
              .addLeftJustified(new JLabel(I18n.text("common.password.Lbl")))
              .addLeftJustified(passwordField)
              .addLeftJustified(
                  new JLabel(I18n.text("settings.SelectionComponentFactory.forum.otp")))
              .addLeftJustified(otpField)
              .addVerticalStrut(5)
              .addLeftJustified(
                  new JPanelBuilder()
                      .boxLayoutHorizontal()
                      .add(
                          new JButtonBuilder()
                              .title(I18n.text("settings.SelectionComponentFactory.forum.signIn"))
                              .actionListener(this::signIn)
                              .build())
                      .addHorizontalStrut(5)
                      .add(signOutButton)
                      .build())
              .build();

      {
        signOutButton.setEnabled(tokenSetting.isSet());
        EditTriggers.onTextChanged(usernameField, this::checkForUnsaved);
        EditTriggers.onTextChanged(passwordField, this::checkForUnsaved);
        EditTriggers.onTextChanged(otpField, this::checkForUnsaved);
      }

      @Override
      public JComponent getUiComponent() {
        return mainPanel;
      }

      @Override
      public Collection<GameSetting<?>> getSettings() {
        return List.of(uidSetting, usernameSetting, tokenSetting);
      }

      @Override
      public boolean isWide() {
        return true;
      }

      private void checkForUnsaved() {
        final boolean unsaved =
            !usernameField.getText().equals(credentialToString(usernameSetting::getValue))
                || passwordField.getDocument().getLength() > 0
                || !otpField.getText().isEmpty();
        publish(
            unsaved
                ? SettingEdit.notSaved(
                    I18n.text("settings.SelectionComponentFactory.forum.unsaved"))
                : SettingEdit.of());
      }

      private void signIn() {
        final String username = usernameField.getText();
        if (username.isBlank()) {
          publish(
              SettingEdit.notSaved(
                  I18n.text("settings.SelectionComponentFactory.forum.missingLogin")));
          return;
        }
        final String password = new String(passwordField.getPassword());
        final @Nullable String otp = Strings.emptyToNull(otpField.getText());
        try {
          final TokenInfo tokenInfo =
              BackgroundTaskRunner.runInBackgroundAndReturn(
                  I18n.text("settings.SelectionComponentFactory.forum.fetchingToken"),
                  () -> new NodeBbTokenGenerator(forumUrl).generateToken(username, password, otp));
          passwordField.setText("");
          otpField.setText("");
          replaceLogin(
              SettingEdit.of(
                  trackedUid.enter(tokenInfo.getUserId()),
                  trackedToken.enter(tokenInfo.getToken().toCharArray()),
                  trackedUsername.enter(username.toCharArray())));
        } catch (final InterruptedException e) {
          // The user cancelled, which saves nothing. The interrupt flag of this thread stays off.
        } catch (final RuntimeException e) {
          log.info("Forum sign-in failed at {}", forumUrl, e);
          publish(
              SettingEdit.notSaved(
                  I18n.text(
                      "settings.SelectionComponentFactory.forum.signInFailed",
                      SelectionComponentUiUtils.toSignInProblem(e, username))));
        }
      }

      private void signOut() {
        usernameField.setText("");
        passwordField.setText("");
        otpField.setText("");
        replaceLogin(
            SettingEdit.of(
                trackedUid.enter(null), trackedToken.enter(null), trackedUsername.enter(null)));
      }

      /** Stores the new login, then revokes the old token, which is why there is no Undo. */
      private void replaceLogin(final SettingEdit newLogin) {
        final Optional<Integer> oldUserId = uidSetting.getValue();
        final Optional<char[]> oldToken = tokenSetting.getValue();
        publish(newLogin.withoutUndo());
        signOutButton.setEnabled(tokenSetting.isSet());
        if (oldUserId.isPresent() && oldToken.isPresent()) {
          ThreadRunner.runInNewThread(
              () -> revokeToken(oldUserId.get(), new String(oldToken.get())));
        }
      }

      private void revokeToken(final int userId, final String token) {
        try {
          new NodeBbTokenGenerator(forumUrl).revokeToken(token, userId);
        } catch (final RuntimeException e) {
          log.warn("Failed to revoke the replaced login token at {}", forumUrl, e);
        }
      }

      /** A login has no default. */
      @Override
      public void resetToDefault() {}

      @Override
      public void reset() {
        usernameField.setText(credentialToString(usernameSetting::getValue));
        passwordField.setText("");
        otpField.setText("");
        signOutButton.setEnabled(tokenSetting.isSet());
      }
    };
  }
}
