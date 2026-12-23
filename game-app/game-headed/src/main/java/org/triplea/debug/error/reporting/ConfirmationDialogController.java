package org.triplea.debug.error.reporting;

import feign.FeignException;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.UrlConstants;
import java.net.URI;
import javax.swing.SwingUtilities;
import org.triplea.swing.SwingComponents;
import org.triplea.swing.SwingComponents.DialogWithLinksParams;
import org.triplea.swing.SwingComponents.DialogWithLinksTypes;

/**
 * This controller is responsible for showing success/failure confirmation dialogs after an error
 * report has been submitted.
 */
final class ConfirmationDialogController {
  private ConfirmationDialogController() {}

  static void showFailureConfirmation(final FeignException exception) {
    SwingUtilities.invokeLater(() -> doShowFailureConfirmation(exception));
  }

  private static void doShowFailureConfirmation(final FeignException response) {
    SwingComponents.showDialogWithLinks(
        DialogWithLinksParams.builder()
            .title(I18n.text("lobby.ConfirmationDialogController.failure.title"))
            .dialogType(DialogWithLinksTypes.ERROR)
            .dialogText(
                I18n.text(
                    "lobby.ConfirmationDialogController.failure.message",
                    UrlConstants.GITHUB_ISSUES,
                    response.getMessage()))
            .build());
  }

  static void showSuccessConfirmation(final URI reportLinkCreated) {
    SwingUtilities.invokeLater(() -> doShowSuccessConfirmation(reportLinkCreated));
  }

  private static void doShowSuccessConfirmation(final URI reportLinkCreated) {
    SwingComponents.showDialogWithLinks(
        DialogWithLinksParams.builder()
            .title(I18n.text("lobby.ConfirmationDialogController.success.title"))
            .dialogType(DialogWithLinksTypes.INFO)
            .dialogText(
                I18n.text(
                    "lobby.ConfirmationDialogController.success.message",
                    reportLinkCreated,
                    reportLinkCreated))
            .build());
  }
}
