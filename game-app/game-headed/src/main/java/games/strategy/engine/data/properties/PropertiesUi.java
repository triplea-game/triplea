package games.strategy.engine.data.properties;

import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.List;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * A UI component that displays a collection of game properties and optionally allows them to be
 * edited.
 */
public class PropertiesUi extends JPanel {
  private static final long serialVersionUID = 3870459799384582310L;
  private static final int ROWS_PER_COLUMN = 15;
  private final boolean singleColumn;
  private int nextRow;
  private int labelColumn;

  public PropertiesUi(final GameProperties gameProperties, final boolean editable) {
    this(gameProperties.getEditableProperties(), editable);
  }

  public PropertiesUi(
      final List<? extends IEditableProperty<?>> properties, final boolean editable) {
    this(properties, editable, ROWS_PER_COLUMN);
  }

  private PropertiesUi(
      final List<? extends IEditableProperty<?>> properties,
      final boolean editable,
      final int rowsPerColumn) {
    singleColumn = rowsPerColumn == Integer.MAX_VALUE;
    setLayout(new GridBagLayout());
    for (final IEditableProperty<?> property : properties) {
      if (nextRow >= rowsPerColumn) {
        labelColumn += 2;
        nextRow = 0;
      }
      if (editable) {
        addItem(
            property.getName(),
            PropertyEditorFactory.newEditorComponent(property),
            property.getDescription(),
            property.getRowsNeeded());
      } else {
        addItem(
            property.getName(),
            PropertyEditorFactory.newViewComponent(property),
            property.getDescription(),
            property.getRowsNeeded());
      }
    }
    addVerticalFill();
  }

  /** Lays out every property in one column, for a narrow, scrolling side panel. */
  public static PropertiesUi singleColumn(
      final GameProperties gameProperties, final boolean editable) {
    return new PropertiesUi(gameProperties.getEditableProperties(), editable, Integer.MAX_VALUE);
  }

  /**
   * Adds a blank label as vertical fill, so that the label/item pairs are aligned to the top of the
   * panel and are not grouped in the center if the parent component is taller than the panel.
   */
  private void addVerticalFill() {
    final GridBagConstraints constraints = new GridBagConstraints();
    constraints.gridx = 0;
    // below every row; with several columns, the first column's rows end at ROWS_PER_COLUMN
    constraints.gridy = singleColumn ? nextRow : 99;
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
    if (singleColumn) {
      // one left edge for the labels and one for the editors, so the list scans top to bottom
      labelConstraints.insets = new Insets(6, 10, 0, 12);
      labelConstraints.anchor = GridBagConstraints.BASELINE_LEADING;
    } else {
      labelConstraints.insets = new Insets(10, 10, 0, 0);
      labelConstraints.anchor = GridBagConstraints.NORTHEAST;
    }
    labelConstraints.fill = GridBagConstraints.NONE;
    add(label, labelConstraints);
    // Add the component with its constraints
    final GridBagConstraints itemConstraints = new GridBagConstraints();
    itemConstraints.gridx = labelColumn + 1;
    itemConstraints.gridy = nextRow;
    itemConstraints.gridheight = rowsNeeded;
    itemConstraints.insets = singleColumn ? new Insets(6, 0, 0, 10) : new Insets(10, 10, 0, 10);
    itemConstraints.weightx = 1.0;
    itemConstraints.anchor =
        singleColumn ? GridBagConstraints.BASELINE_LEADING : GridBagConstraints.WEST;
    itemConstraints.fill = GridBagConstraints.NONE;
    add(item, itemConstraints);
    label.setLabelFor(item);
    if (tooltip != null && tooltip.length() > 0) {
      label.setToolTipText(tooltip);
      item.setToolTipText(tooltip);
    }
    nextRow += rowsNeeded;
  }
}
