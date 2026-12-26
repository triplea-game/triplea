package games.strategy.engine.data.properties;

import com.formdev.flatlaf.util.UIScale;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JViewport;
import javax.swing.SwingConstants;
import javax.swing.UIManager;

/**
 * Lays out property rows one under another for a side panel of any width. The labels share one
 * column, which gives way to the widest editor by wrapping long names onto more lines; a checkbox
 * carries its own name and wraps it across the whole row.
 */
final class SingleColumnLayout implements LayoutManager {
  /** The label column stays wide enough for about this many characters. */
  private static final int MIN_LABEL_CHARS = 22;

  private static final int SIDE_PADDING = 10;
  private static final int ROW_GAP = 6;
  private static final int LABEL_GAP = 12;

  private final List<Row> rows = new ArrayList<>();

  /**
   * One property: its name shown on {@code label} beside {@code editor}, or with no label, on the
   * editor itself.
   */
  private record Row(String name, @Nullable JLabel label, JComponent editor) {
    JComponent nameHolder() {
      return label == null ? editor : label;
    }
  }

  /** Adds a row of components the container already holds. */
  void addRow(final String name, @Nullable final JLabel label, final JComponent editor) {
    final Row row = new Row(name, label, editor);
    rows.add(row);
    // a wrapped name is HTML, which must not reach screen readers
    row.nameHolder().getAccessibleContext().setAccessibleName(name);
    setText(row.nameHolder(), name);
  }

  @Override
  public void addLayoutComponent(final String name, final Component comp) {}

  @Override
  public void removeLayoutComponent(final Component comp) {}

  @Override
  public Dimension preferredLayoutSize(final Container parent) {
    final int width = horizontalChrome(parent) + Math.max(labelRowsWidth(), checkBoxRowsWidth());
    return new Dimension(width, layOut(parent, widthToFill(parent, width), false));
  }

  @Override
  public Dimension minimumLayoutSize(final Container parent) {
    final FontMetrics metrics = parent.getFontMetrics(parent.getFont());
    final int minNameWidth =
        Math.round(MIN_LABEL_CHARS * metrics.stringWidth("abcdefghijklmnopqrstuvwxyz") / 26f);
    int minLabelWidth = 0;
    int minCheckBoxWidth = 0;
    for (final Row row : rows) {
      final int nameWidth = Math.min(nameWidth(row), minNameWidth);
      if (row.label() == null) {
        minCheckBoxWidth = Math.max(minCheckBoxWidth, textOverhead(row.editor()) + nameWidth);
      } else {
        minLabelWidth = Math.max(minLabelWidth, textOverhead(row.label()) + nameWidth);
      }
    }
    final int labelRowsWidth =
        minLabelWidth == 0 ? 0 : minLabelWidth + UIScale.scale(LABEL_GAP) + editorColumnWidth();
    final int width = horizontalChrome(parent) + Math.max(labelRowsWidth, minCheckBoxWidth);
    return new Dimension(width, preferredLayoutSize(parent).height);
  }

  @Override
  public void layoutContainer(final Container parent) {
    layOut(parent, parent.getWidth(), true);
  }

  /**
   * Wraps every name to fit the rows into {@code width}, and returns the height they then take.
   *
   * @param place Whether to also move the components to their places.
   */
  private int layOut(final Container parent, final int width, final boolean place) {
    final Insets insets = parent.getInsets();
    final int rowGap = UIScale.scale(ROW_GAP);
    final int labelGap = UIScale.scale(LABEL_GAP);
    final int left = insets.left + UIScale.scale(SIDE_PADDING);
    final int rowWidth = width - horizontalChrome(parent);
    final int labelColumn = Math.min(labelColumnWidth(), rowWidth - labelGap - editorColumnWidth());
    int y = insets.top;
    for (final Row row : rows) {
      y += rowGap;
      if (row.label() == null) {
        final Dimension size = wrap(row, rowWidth);
        if (place) {
          row.editor().setBounds(left, y, size.width, size.height);
        }
        y += size.height;
      } else {
        final Dimension labelSize = wrap(row, labelColumn);
        final Dimension editorSize = row.editor().getPreferredSize();
        final int labelBaseline = row.label().getBaseline(labelSize.width, labelSize.height);
        final int editorBaseline = row.editor().getBaseline(editorSize.width, editorSize.height);
        // the editor lines up with the first line of its label
        final int baselineDifference =
            labelBaseline >= 0 && editorBaseline >= 0 ? editorBaseline - labelBaseline : 0;
        final int labelY = y + Math.max(0, baselineDifference);
        final int editorY = y + Math.max(0, -baselineDifference);
        if (place) {
          row.label().setBounds(left, labelY, labelSize.width, labelSize.height);
          row.editor()
              .setBounds(
                  left + labelColumn + labelGap, editorY, editorSize.width, editorSize.height);
        }
        y = Math.max(labelY + labelSize.height, editorY + editorSize.height);
      }
    }
    return y + UIScale.scale(SIDE_PADDING) + insets.bottom;
  }

  /** Width the rows will get: the scroll pane's, or until it is shown, {@code preferredWidth}. */
  private static int widthToFill(final Container parent, final int preferredWidth) {
    if (parent.getParent() instanceof JViewport viewport && viewport.getWidth() > 0) {
      return viewport.getWidth();
    }
    return parent.getWidth() > 0 ? parent.getWidth() : preferredWidth;
  }

  private static int horizontalChrome(final Container parent) {
    final Insets insets = parent.getInsets();
    return insets.left + insets.right + 2 * UIScale.scale(SIDE_PADDING);
  }

  private int labelRowsWidth() {
    final int labelColumnWidth = labelColumnWidth();
    return labelColumnWidth == 0
        ? 0
        : labelColumnWidth + UIScale.scale(LABEL_GAP) + editorColumnWidth();
  }

  /** Width of the longest label, unwrapped. */
  private int labelColumnWidth() {
    int width = 0;
    for (final Row row : rows) {
      if (row.label() != null) {
        width = Math.max(width, textOverhead(row.label()) + nameWidth(row));
      }
    }
    return width;
  }

  private int editorColumnWidth() {
    int width = 0;
    for (final Row row : rows) {
      if (row.label() != null) {
        width = Math.max(width, row.editor().getPreferredSize().width);
      }
    }
    return width;
  }

  private int checkBoxRowsWidth() {
    int width = 0;
    for (final Row row : rows) {
      if (row.label() == null) {
        width = Math.max(width, textOverhead(row.editor()) + nameWidth(row));
      }
    }
    return width;
  }

  private static int nameWidth(final Row row) {
    final JComponent holder = row.nameHolder();
    return holder.getFontMetrics(holder.getFont()).stringWidth(row.name());
  }

  /** Width a component adds to its text: its insets, and a checkbox's box. */
  private static int textOverhead(final JComponent component) {
    final Insets insets = component.getInsets();
    int overhead = insets.left + insets.right;
    if (component instanceof AbstractButton button) {
      final Icon icon =
          button.getIcon() == null ? UIManager.getIcon("CheckBox.icon") : button.getIcon();
      overhead += (icon == null ? 0 : icon.getIconWidth()) + button.getIconTextGap();
    }
    return overhead;
  }

  /** Breaks the row's name into lines that fit {@code width}, and returns the holder's size. */
  private static Dimension wrap(final Row row, final int width) {
    final JComponent holder = row.nameHolder();
    final List<String> lines =
        lines(
            row.name(),
            holder.getFontMetrics(holder.getFont()),
            Math.max(1, width - textOverhead(holder)));
    if (lines.size() == 1) {
      setText(holder, row.name());
    } else {
      final StringBuilder html = new StringBuilder("<html>");
      for (final String line : lines) {
        if (html.length() > "<html>".length()) {
          html.append("<br>");
        }
        html.append(escapeHtml(line));
      }
      setText(holder, html.append("</html>").toString());
    }
    if (holder instanceof AbstractButton button) {
      // keep the box beside the first line of a wrapped name
      button.setVerticalTextPosition(
          lines.size() == 1 ? SwingConstants.CENTER : SwingConstants.TOP);
    }
    return holder.getPreferredSize();
  }

  /** Breaks {@code text} at spaces into lines no wider than {@code width}, where words allow. */
  static List<String> lines(final String text, final FontMetrics metrics, final int width) {
    final List<String> lines = new ArrayList<>();
    final StringBuilder line = new StringBuilder();
    for (final String word : text.trim().split("\\s+")) {
      if (!line.isEmpty() && metrics.stringWidth(line + " " + word) > width) {
        lines.add(line.toString());
        line.setLength(0);
      }
      if (!line.isEmpty()) {
        line.append(' ');
      }
      line.append(word);
    }
    lines.add(line.toString());
    return lines;
  }

  private static String escapeHtml(final String text) {
    return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }

  private static void setText(final JComponent holder, final String text) {
    if (holder instanceof JLabel label) {
      label.setText(text);
    } else if (holder instanceof AbstractButton button) {
      button.setText(text);
    }
  }
}
