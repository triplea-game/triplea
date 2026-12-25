package games.strategy.engine.framework.startup.ui;

import static org.assertj.core.api.Assertions.assertThat;

import com.formdev.flatlaf.FlatLightLaf;
import java.awt.Font;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

final class LaunchScreenStyleTest {
  @AfterEach
  void restoreLookAndFeel() throws Exception {
    UIManager.put("defaultFont", null);
    UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
  }

  @Test
  void menuItemFontFollowsLookAndFeelFontSize() throws Exception {
    installLookAndFeelWithFontSize(12);
    final JButton button = new JButton("Play");
    LaunchScreenStyle.styleAsMenuItem(button, 10);
    assertThat(button.getFont().getSize()).isEqualTo(22);

    installLookAndFeelWithFontSize(18);
    SwingUtilities.updateComponentTreeUI(button);

    assertThat(button.getFont().getSize()).isEqualTo(28);
  }

  @Test
  void hoveredButtonFontsFollowLookAndFeelFontSize() throws Exception {
    installLookAndFeelWithFontSize(12);
    final JButton menuItem = new JButton("Engine Preferences");
    LaunchScreenStyle.styleAsMenuItem(menuItem, 10);
    final JButton textButton = new JButton("Select Game");
    LaunchScreenStyle.install(textButton);
    menuItem.getModel().setRollover(true);
    textButton.getModel().setRollover(true);

    installLookAndFeelWithFontSize(18);
    SwingUtilities.updateComponentTreeUI(menuItem);
    SwingUtilities.updateComponentTreeUI(textButton);

    assertThat(menuItem.getFont().getSize()).isEqualTo(28);
    assertThat(textButton.getFont().getSize()).isEqualTo(18);
  }

  @Test
  void primaryButtonFontFollowsLookAndFeelFontSizeAndStaysBold() throws Exception {
    installLookAndFeelWithFontSize(12);
    final JButton button = new JButton("Play");
    LaunchScreenStyle.styleAsPrimary(button, 10);
    assertThat(button.getFont().getSize()).isEqualTo(22);

    installLookAndFeelWithFontSize(18);
    SwingUtilities.updateComponentTreeUI(button);

    assertThat(button.getFont().getSize()).isEqualTo(28);
    assertThat(button.getFont().isBold()).isTrue();
  }

  private static void installLookAndFeelWithFontSize(final int size) throws Exception {
    UIManager.put("defaultFont", new Font(Font.DIALOG, Font.PLAIN, size));
    UIManager.setLookAndFeel(FlatLightLaf.class.getName());
  }
}
