package games.strategy.engine.lobby.moderator.toolbox.tabs.bad.words;

import games.strategy.engine.framework.I18n;
import java.util.List;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import lombok.Builder;
import org.triplea.http.client.lobby.moderator.toolbox.words.ToolboxBadWordsClient;

/** Model object interacts with backend, does not hold state and is not aware of UI components. */
@Builder
class BadWordsTabModel {

  @Nonnull private final ToolboxBadWordsClient toolboxBadWordsClient;

  static List<String> fetchTableHeaders() {
    return List.of(I18n.text("lobby.BadWordsTabModel.badWord"), "");
  }

  /**
   * Returns a "2 x N " list of lists. The first column value is the bad word value from the bad
   * words table, the second column value is the "remove" button.
   */
  List<List<String>> fetchTableData() {
    return toolboxBadWordsClient.getBadWords().stream()
        .map(word -> List.of(word, BadWordsTabActions.removeButtonText()))
        .collect(Collectors.toList());
  }

  void removeBadWord(final String wordToRemove) {
    toolboxBadWordsClient.removeBadWord(wordToRemove);
  }

  void addBadWord(final String newBadWord) {
    toolboxBadWordsClient.addBadWord(newBadWord);
  }
}
