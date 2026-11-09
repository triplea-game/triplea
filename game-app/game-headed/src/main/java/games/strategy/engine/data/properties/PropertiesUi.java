package games.strategy.engine.data.properties;

import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.util.List;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;

/**
 * A UI component that displays a collection of game properties and optionally allows them to be
 * edited.
 */
public class PropertiesUi extends JPanel {
  private static final long serialVersionUID = 3870459799384582310L;
  private static final int ROWS_PER_COLUMN = 15;
  private int nextRow;
  private int labelColumn;

  public PropertiesUi(final GameProperties gameProperties, final boolean editable) {
    this(gameProperties.getEditableProperties(), editable);
  }

  public PropertiesUi(
      final List<? extends IEditableProperty<?>> properties, final boolean editable) {
    setLayout(new GridBagLayout());
    for (final IEditableProperty<?> property : properties) {
      if (nextRow >= ROWS_PER_COLUMN) {
        labelColumn += 2;
        nextRow = 0;
      }
      addItem(
          property.getName(),
          component(property, editable),
          property.getDescription(),
          property.getRowsNeeded());
    }
    addVerticalFill();
  }

  private PropertiesUi(
      final List<? extends IEditableProperty<?>> properties,
      final boolean editable,
      final SingleColumnLayout layout) {
    setLayout(layout);
    for (final IEditableProperty<?> property : properties) {
      final JComponent item = component(property, editable);
      final String tooltip = property.getDescription();
      if (tooltip != null && !tooltip.isEmpty()) {
        item.setToolTipText(tooltip);
      }
      if (item instanceof JCheckBox checkBox) {
        // the name is the checkbox's own text, so clicking it toggles the box
        checkBox.setHorizontalAlignment(SwingConstants.LEADING);
        add(checkBox);
        layout.addRow(property.getName(), null, checkBox);
      } else {
        final JLabel label = new JLabel();
        label.setLabelFor(item);
        label.setToolTipText(item.getToolTipText());
        add(label);
        add(item);
        layout.addRow(property.getName(), label, item);
      }
    }
  }

  /**
   * Lays out every property in one column for a side panel of any width: it takes the width of the
   * scroll pane it sits in, and long names wrap onto more lines instead of scrolling sideways.
   */
  public static PropertiesUi singleColumn(
      final GameProperties gameProperties, final boolean editable) {
    return new SingleColumn(gameProperties.getEditableProperties(), editable);
  }

  private static JComponent component(final IEditableProperty<?> property, final boolean editable) {
    return editable
        ? PropertyEditorFactory.newEditorComponent(property)
        : PropertyEditorFactory.newViewComponent(property);

  }

  /**
   * Adds a blank label as vertical fill, so that the label/item pairs are aligned to the top of the
   * panel and are not grouped in the center if the parent component is taller than the panel.
   */
  private void addVerticalFill() {
    final GridBagConstraints constraints = new GridBagConstraints();
    constraints.gridx = 0;
    constraints.gridy = 99;
    constraints.insets = new Insets(10, 0, 0, 0);
    constraints.weighty = 1.0;
    constraints.fill = GridBagConstraints.VERTICAL;
    final JLabel verticalFillLabel = new JLabel();
    add(verticalFillLabel, constraints);
  }

  private void addItem(
      final String labelText, final JComponent item, final String tooltip, final int rowsNeeded) {
    // Create the label and its constraints
    final JLabel label = new JLabel(labelText);
    final GridBagConstraints labelConstraints = new GridBagConstraints();
    labelConstraints.gridx = labelColumn;
    labelConstraints.gridy = nextRow;
    labelConstraints.gridheight = rowsNeeded;
    labelConstraints.insets = new Insets(10, 10, 0, 0);
    labelConstraints.anchor = GridBagConstraints.NORTHEAST;
    labelConstraints.fill = GridBagConstraints.NONE;
    add(label, labelConstraints);
    // Add the component with its constraints
    final GridBagConstraints itemConstraints = new GridBagConstraints();
    itemConstraints.gridx = labelColumn + 1;
    itemConstraints.gridy = nextRow;
    itemConstraints.gridheight = rowsNeeded;
    itemConstraints.insets = new Insets(10, 10, 0, 10);
    itemConstraints.weightx = 1.0;
    itemConstraints.anchor = GridBagConstraints.WEST;
    itemConstraints.fill = GridBagConstraints.NONE;
    add(item, itemConstraints);
    label.setLabelFor(item);
    if (tooltip != null && tooltip.length() > 0) {
      label.setToolTipText(tooltip);
      item.setToolTipText(tooltip);
    }
    nextRow += rowsNeeded;
  }

  private static final class SingleColumn extends PropertiesUi implements Scrollable {
    private static final long serialVersionUID = -2236405834611095310L;

    SingleColumn(final List<? extends IEditableProperty<?>> properties, final boolean editable) {
      super(properties, editable, new SingleColumnLayout());
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
      return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(
        final Rectangle visibleRect, final int orientation, final int direction) {
      return getFontMetrics(getFont()).getHeight();
    }

    @Override
    public int getScrollableBlockIncrement(
        final Rectangle visibleRect, final int orientation, final int direction) {
      return orientation == SwingConstants.VERTICAL ? visibleRect.height : visibleRect.width;
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
      return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
      // fill a viewport taller than the list, as a plain panel would
      return getParent() instanceof JViewport viewport
          && viewport.getHeight() > getPreferredSize().height;
    }
  }
}
