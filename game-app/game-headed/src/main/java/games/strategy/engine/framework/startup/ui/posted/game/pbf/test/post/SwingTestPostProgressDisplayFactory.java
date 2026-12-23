package games.strategy.engine.framework.startup.ui.posted.game.pbf.test.post;

import games.strategy.engine.framework.I18n;
import java.util.function.Supplier;
import org.triplea.swing.ProgressWindow;
import org.triplea.swing.SwingComponents;

public class SwingTestPostProgressDisplayFactory implements Supplier<TestPostProgressDisplay> {

  @Override
  public TestPostProgressDisplay get() {
    final ProgressWindow progressWindow =
        new ProgressWindow(null, I18n.text("setup.SwingTestPostProgressDisplayFactory.testing"));

    progressWindow.setVisible(true);

    return new TestPostProgressDisplay() {
      @Override
      public void showSuccess(final String message) {
        SwingComponents.showDialog(
            null,
            I18n.text("setup.SwingTestPostProgressDisplayFactory.title"),
            I18n.text("setup.SwingTestPostProgressDisplayFactory.success"));
      }

      @Override
      public void showFailure(final Throwable throwable) {
        SwingComponents.showWarning(
            null,
            I18n.text("setup.SwingTestPostProgressDisplayFactory.title"),
            throwable.getMessage());
      }

      @Override
      public void close() {
        progressWindow.setVisible(false);
      }
    };
  }
}
