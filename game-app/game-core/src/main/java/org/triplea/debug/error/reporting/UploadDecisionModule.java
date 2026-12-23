package org.triplea.debug.error.reporting;

import feign.FeignException;
import javax.swing.JFrame;
import lombok.experimental.UtilityClass;
import org.triplea.config.product.ProductVersionReader;
import org.triplea.debug.LoggerRecord;
import org.triplea.debug.error.reporting.formatting.ErrorReportTitleFormatter;
import org.triplea.http.client.error.report.CanUploadErrorReportResponse;
import org.triplea.http.client.error.report.CanUploadRequest;
import org.triplea.http.client.error.report.ErrorReportClient;

/**
 * Decision module to handle the case where a user wishes to report an error to TripleA. First we
 * need to invoke the 'can-upload' API on the server which will tell us if there is an existing bug
 * report. If so we render a window that will let them see the bug report, otherwise we show the bug
 * upload report form.
 */
@UtilityClass
public class UploadDecisionModule {

  public static void processUploadDecision(
      final JFrame parentWindow, final ErrorReportClient uploader, final LoggerRecord logRecord) {

    final var canUploadRequest =
        CanUploadRequest.builder()
            .errorTitle(ErrorReportTitleFormatter.createTitle(logRecord))
            .gameVersion(ProductVersionReader.getCurrentVersion().toString())
            .build();

    final CanUploadErrorReportResponse canUploadErrorReportResponse;
    try {
      canUploadErrorReportResponse = uploader.canUploadErrorReport(canUploadRequest);
    } catch (final FeignException e) {
      ConfirmationDialogController.showFailureConfirmation(e);
      return;
    }

    if (canUploadErrorReportResponse.getCanUpload()) {
      StackTraceReportView.showWindow(parentWindow, uploader, logRecord);
    } else {
      CanNotUploadSwingView.showView(parentWindow, canUploadErrorReportResponse);
    }
  }
}
