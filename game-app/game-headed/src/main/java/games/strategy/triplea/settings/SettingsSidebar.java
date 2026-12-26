package games.strategy.triplea.settings;

import games.strategy.engine.framework.I18n;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.DefaultListSelectionModel;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;

/** The list of pages on the left of the settings window, under a heading per group. */
final class SettingsSidebar {
  /** Holds the headings, as {@link SettingsPage.Group}s, next to the {@link SettingsPage}s. */
  private final DefaultListModel<Object> entries = new DefaultListModel<>();

  private final JList<Object> list = new JList<>(entries);
  private final JPanel panel =
      new JPanel(new BorderLayout()) {
        private static final long serialVersionUID = 1L;

        @Override
        public void updateUI() {
          super.updateUI();
          setBackground(SettingsStyle.sidebarBackground());
          setBorder(
              BorderFactory.createCompoundBorder(
                  BorderFactory.createMatteBorder(0, 0, 0, 1, SettingsStyle.separator()),
                  BorderFactory.createEmptyBorder(6, 10, 10, 10)));
        }
      };

  SettingsSidebar(final Consumer<SettingsPage> onSelect) {
    for (final SettingsPage.Group group : SettingsPage.Group.values()) {
      entries.addElement(group);
      for (final SettingsPage page : SettingsPage.values()) {
        if (page.getGroup() == group) {
          entries.addElement(page);
        }
      }
    }
    list.setSelectionModel(new PagesOnlySelectionModel());
    list.setOpaque(false);
    list.setCellRenderer(newRenderer());
    list.getAccessibleContext().setAccessibleName(I18n.text("settings.SettingsSidebar.pages"));
    list.addListSelectionListener(
        e -> {
          if (!e.getValueIsAdjusting()) {
            onSelect.accept(getSelected());
          }
        });
    panel.add(list, BorderLayout.CENTER);
  }

  JComponent getComponent() {
    return panel;
  }

  SettingsPage getSelected() {
    return (SettingsPage) list.getSelectedValue();
  }

  void select(final SettingsPage page) {
    list.setSelectedValue(page, true);
  }

  private static ListCellRenderer<Object> newRenderer() {
    final JLabel label = new JLabel();
    return (final JList<?> source,
        final Object entry,
        final int index,
        final boolean selected,
        final boolean focused) -> render(label, entry, selected);
  }

  private static Component render(final JLabel label, final Object entry, final boolean selected) {
    if (entry instanceof SettingsPage.Group group) {
      label.setText(group.getTitle());
      label.setFont(SettingsStyle.font(Font.BOLD, 0.9f));
      label.setForeground(SettingsStyle.mutedForeground());
      label.setBorder(BorderFactory.createEmptyBorder(12, 10, 4, 10));
      label.setOpaque(false);
    } else {
      label.setText(((SettingsPage) entry).getTitle());
      label.setFont(SettingsStyle.font(Font.PLAIN, 1));
      label.setForeground(selected ? Color.WHITE : UIManager.getColor("Label.foreground"));
      label.setBackground(SettingsStyle.ACCENT);
      label.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 24));
      label.setOpaque(selected);
    }
    return label;
  }

  /** Lets the arrow keys and clicks skip the headings, and always keeps a page selected. */
  private final class PagesOnlySelectionModel extends DefaultListSelectionModel {
    private static final long serialVersionUID = 1L;

    PagesOnlySelectionModel() {
      setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    }

    @Override
    public void setSelectionInterval(final int anchor, final int lead) {
      if (entries.get(lead) instanceof SettingsPage) {
        super.setSelectionInterval(anchor, lead);
        return;
      }
      // a heading always has pages below it, but the first one has none above it
      final boolean movingUp = lead < getMinSelectionIndex() && lead > 0;
      final int page = movingUp ? lead - 1 : lead + 1;
      super.setSelectionInterval(page, page);
    }

    @Override
    public void removeSelectionInterval(final int from, final int to) {
      // one page is always selected, also after Ctrl+click on it
    }

    @Override
    public void clearSelection() {
      // see above
    }
  }
}
