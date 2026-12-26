package games.strategy.engine.framework.startup.ui.panels.main.game.selector;

import com.google.common.html.HtmlEscapers;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.SavedMapException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import lombok.AllArgsConstructor;

/** What to ask the player about a save game that has a {@link SavedMapException.Problem}. */
record SavedMapQuestion(List<String> paragraphs, List<Answer> answers) {

  /** What the player can get for the map from the download server. */
  enum Download {
    /** The list of maps is not known, eg: because the player is offline. */
    UNKNOWN,
    NONE,
    NEW_MAP,
    UPDATE
  }

  @AllArgsConstructor
  enum Answer {
    DOWNLOAD("startup.SavedMap.btn.Download.Lbl"),
    UPDATE("startup.SavedMap.btn.Update.Lbl"),
    OPEN_ANYWAY("startup.SavedMap.btn.OpenAnyway.Lbl"),
    CANCEL("common.cancel");

    private final String textKey;

    /** The label of the button. */
    @Override
    public String toString() {
      return I18n.text(textKey);
    }
  }

  static SavedMapQuestion about(final SavedMapException problem, final Download download) {
    final List<String> paragraphs = new ArrayList<>(List.of(problem.getMessage()));
    final List<Answer> answers = new ArrayList<>();
    if (problem.needsOtherMap()) {
      addDownload(problem, download, paragraphs, answers);
    }
    switch (problem.getProblem()) {
      case NOT_INSTALLED -> {
        // there is nothing to open the save with
      }
      case OTHER_VERSION -> {
        paragraphs.add(I18n.text("startup.SavedMap.RiskOfOpening"));
        answers.add(Answer.OPEN_ANYWAY);
      }
      case OTHER_ENGINE -> {
        paragraphs.add(I18n.text("startup.SavedMap.RiskOfOpeningInOtherEngine"));
        answers.add(Answer.OPEN_ANYWAY);
      }
      case DOES_NOT_FIT -> paragraphs.add(I18n.text("startup.SavedMap.SaveIsUnchanged"));
    }
    answers.add(Answer.CANCEL);
    return new SavedMapQuestion(List.copyOf(paragraphs), List.copyOf(answers));
  }

  private static void addDownload(
      final SavedMapException problem,
      final Download download,
      final List<String> paragraphs,
      final List<Answer> answers) {
    switch (download) {
      case UNKNOWN -> paragraphs.add(I18n.text("startup.SavedMap.ListUnavailable"));
      case NEW_MAP -> {
        paragraphs.add(I18n.text("startup.SavedMap.CanDownload"));
        answers.add(Answer.DOWNLOAD);
      }
      case UPDATE -> {
        paragraphs.add(I18n.text("startup.SavedMap.CanUpdate"));
        answers.add(Answer.UPDATE);
      }
      case NONE ->
          paragraphs.add(
              I18n.text(
                  problem.getProblem() == SavedMapException.Problem.NOT_INSTALLED
                      ? "startup.SavedMap.NoDownload"
                      : "startup.SavedMap.NoUpdate"));
    }
  }

  /** Escapes the text, because the name of the map comes from the save file. */
  String toHtml() {
    return paragraphs.stream()
        .map(paragraph -> "<p>" + HtmlEscapers.htmlEscaper().escape(paragraph) + "</p>")
        .collect(Collectors.joining("<br>", "<html><body style='width: 320px'>", "</body></html>"));
  }

  /** Never the one that is risky. */
  Answer defaultAnswer() {
    return answers.getFirst() == Answer.OPEN_ANYWAY ? Answer.CANCEL : answers.getFirst();
  }
}
