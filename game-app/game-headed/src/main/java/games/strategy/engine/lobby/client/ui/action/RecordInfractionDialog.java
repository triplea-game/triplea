package games.strategy.engine.lobby.client.ui.action;

import com.google.common.annotations.VisibleForTesting;
import java.awt.Component;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JRadioButton;
import javax.swing.JTextField;
import lombok.RequiredArgsConstructor;
import org.triplea.http.client.lobby.moderator.InfractionLevel;
import org.triplea.http.client.lobby.moderator.PlayerSummary;
import org.triplea.http.client.lobby.moderator.PlayerSummary.Infraction;
import org.triplea.http.client.lobby.moderator.PlayerSummary.Penalty;
import org.triplea.http.client.lobby.moderator.RecordInfractionRequest;
import org.triplea.java.DateTimeFormatterUtil;
import org.triplea.swing.DocumentListenerBuilder;
import org.triplea.swing.JButtonBuilder;
import org.triplea.swing.JDialogBuilder;
import org.triplea.swing.JTextAreaBuilder;
import org.triplea.swing.JTextFieldBuilder;
import org.triplea.swing.SwingComponents;
import org.triplea.swing.jpanel.JPanelBuilder;

/** Shows a player's earlier infractions, and asks for the level and the reason of a new one. */
@RequiredArgsConstructor
class RecordInfractionDialog {
  record Choice(InfractionLevel level, String penalty, String reason, int knownInfractionCount) {}

  private final String playerName;
  private final PlayerSummary player;
  private final String initialReason;
  private final Consumer<Choice> onRecord;

  private final Map<InfractionLevel, JRadioButton> levelButtons =
      new EnumMap<>(InfractionLevel.class);

  void show(final JFrame parent) {
    final JDialog dialog =
        new JDialogBuilder()
            .parent(parent)
            .title("Record Infraction: " + playerName)
            .add(this::buildContent)
            .escapeKeyCloses()
            .build();
    dialog.setLocationRelativeTo(parent);
    dialog.setVisible(true);
  }

  private Component buildContent(final JDialog dialog) {
    final JButton recordButton = new JButtonBuilder("Record").enabled(false).build();
    final JTextField reason =
        new JTextFieldBuilder()
            .columns(40)
            .maxLength(RecordInfractionRequest.MAX_REASON_LENGTH)
            .text(initialReason)
            .build();
    final Runnable updateRecordButton =
        () ->
            recordButton.setEnabled(
                !reason.getText().isBlank()
                    && levelButtons.values().stream().anyMatch(JRadioButton::isSelected));
    new DocumentListenerBuilder(updateRecordButton).attachTo(reason);

    final var levels = new JPanelBuilder().border(10).boxLayoutVertical();
    for (final Penalty penalty : player.getPenalties()) {
      final JRadioButton button =
          new JRadioButton(describe(penalty.getLevel()) + ": " + penalty.getDescription());
      button.addActionListener(e -> updateRecordButton.run());
      levelButtons.put(penalty.getLevel(), button);
      levels.add(button);
    }
    SwingComponents.assignToButtonGroup(levelButtons.values().toArray(JRadioButton[]::new));

    recordButton.addActionListener(
        e -> {
          dialog.dispose();
          onRecord.accept(readChoice(reason.getText().strip()));
        });

    return new JPanelBuilder()
        .border(10)
        .borderLayout()
        .addNorth(buildEarlierInfractions(player.getInfractions()))
        .addCenter(levels.build())
        .addSouth(
            new JPanelBuilder()
                .borderLayout()
                .addNorth(
                    new JPanelBuilder()
                        .flowLayout()
                        .addLabel("Reason (the player sees it):")
                        .add(reason)
                        .build())
                .addSouth(
                    new JPanelBuilder()
                        .flowLayout()
                        .add(recordButton)
                        .add(new JButtonBuilder("Cancel").actionListener(dialog::dispose).build())
                        .build())
                .build())
        .build();
  }

  private Choice readChoice(final String reason) {
    final Penalty chosen =
        player.getPenalties().stream()
            .filter(penalty -> levelButtons.get(penalty.getLevel()).isSelected())
            .findAny()
            .orElseThrow();
    return new Choice(
        chosen.getLevel(), chosen.getDescription(), reason, player.getInfractions().size());
  }

  private static String describe(final InfractionLevel level) {
    return switch (level) {
      case NUISANCE -> "Nuisance (spam, attention-seeking)";
      case HOSTILE -> "Hostile (hounding someone, \"Hitler wasn't wrong about everything\")";
      case OUT -> "Out (praising Nazis, slurs, threats)";
    };
  }

  @VisibleForTesting
  static Component buildEarlierInfractions(final List<Infraction> infractions) {
    return SwingComponents.newJScrollPane(
        new JTextAreaBuilder()
            .readOnly()
            .rows(8)
            .columns(60)
            .text(describeEarlierInfractions(infractions))
            .build());
  }

  @VisibleForTesting
  static String describeEarlierInfractions(final List<Infraction> infractions) {
    return infractions.isEmpty()
        ? "No infractions in the last 12 months."
        : infractions.stream()
            .map(
                infraction ->
                    String.format(
                        "%s  %s: %s",
                        DateTimeFormatterUtil.formatEpochMilli(
                            infraction.getEpochMilliDate(),
                            DateTimeFormatterUtil.FormatOption.WITHOUT_TIMEZONE),
                        infraction.getLevel(),
                        infraction.getReason()))
            .collect(Collectors.joining("\n", "Infractions in the last 12 months:\n", ""));
  }
}
