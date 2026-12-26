package games.strategy.engine.history;

import com.google.common.base.Preconditions;
import com.google.common.collect.Iterables;
import com.google.gson.JsonObject;
import games.strategy.engine.data.Change;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameSequence;
import games.strategy.engine.data.changefactory.ChangeSavers;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.SaveFields;
import games.strategy.engine.data.serializer.SaveRef.RefKind;
import javax.annotation.Nullable;
import lombok.RequiredArgsConstructor;

/**
 * The history of a game as a sequence of JSON records. Each one is a change, see {@link
 * ChangeSavers}, or a node of the history: {@code {"node":LABEL, ..fields}}. A node belongs to the
 * last one before it that can hold it, eg: an event to the last step.
 *
 * <p>Writing a record doesn't need the earlier ones, so a running game can append to its history.
 *
 * <p>Labels and field names are part of the save format, so they never change once released.
 */
@RequiredArgsConstructor
public final class HistoryRecords {
  private static final String CHANGE = "change";
  private static final String NODE = "node";
  private static final String TITLE = "title";
  private static final String RENDERING_DATA = "data";

  private final GameRefResolver refs;

  /**
   * Returns the whole history of the game, writing each record when it is asked for. Adding all of
   * them to the game at its start gives the same history.
   */
  public Iterable<JsonObject> writeAll() {
    return Iterables.transform(refs.getData().getHistory().getRecords(), this::write);
  }

  private JsonObject write(final SerializationWriter record) {
    return switch (record) {
      case RoundHistorySerializer round -> writeRound(round.getRoundNo());
      case StepHistorySerializer step ->
          writeStep(
              step.getStepName(),
              step.getDelegateName(),
              step.getGamePlayer(),
              step.getDisplayName());
      case EventHistorySerializer event ->
          writeEvent(event.getEventName(), event.getRenderingData());
      case EventChildWriter child -> writeEventChild(child.getText(), child.getRenderingData());
      case ChangeSerializationWriter change -> writeChange(change.getChange());
    };
  }

  public JsonObject writeRound(final int round) {
    final SaveFields out = newNode("round");
    out.put("number", round);
    return out.json();
  }

  public JsonObject writeStep(
      final String stepName,
      final String delegateName,
      final @Nullable GamePlayer player,
      final String title) {
    final SaveFields out = newNode("step");
    out.put("name", stepName);
    out.put("delegate", delegateName);
    out.put("player", player == null ? null : player.getName());
    out.put(TITLE, title);
    return out.json();
  }

  public JsonObject writeEvent(final String title, final @Nullable Object renderingData) {
    return writeRenderable("event", title, renderingData);
  }

  public JsonObject writeEventChild(final String title, final @Nullable Object renderingData) {
    return writeRenderable("child", title, renderingData);
  }

  private JsonObject writeRenderable(
      final String label, final String title, final @Nullable Object renderingData) {
    final SaveFields out = newNode(label);
    out.put(TITLE, title);
    out.json().add(RENDERING_DATA, RenderingData.write(renderingData, refs));
    return out.json();
  }

  public JsonObject writeChange(final Change change) {
    return ChangeSavers.write(change, refs);
  }

  private SaveFields newNode(final String label) {
    final SaveFields out = new SaveFields(new JsonObject(), refs);
    out.put(NODE, label);
    return out;
  }

  /**
   * Adds a record to the history of the game and brings the game to that point: it performs a
   * change, and goes to a round or step. These belong together, because a new relationship
   * remembers the round it began in.
   *
   * @throws RuntimeException if the JSON is not a record, or refers to something unknown.
   */
  public void add(final JsonObject json) {
    final GameData data = refs.getData();
    final HistoryWriter history = data.getHistory().getHistoryWriter();
    Preconditions.checkState(
        !data.getHistory().isSeekingEnabled(), "A history that is viewed performs changes itself");
    final SaveFields in = new SaveFields(json, refs);
    if (in.has(CHANGE)) {
      final Change change = ChangeSavers.read(json, refs);
      data.performChange(change);
      history.addChange(change);
      return;
    }
    switch (in.string(NODE)) {
      case "round" -> {
        final int round = in.number("number");
        data.getSequence().setRound(round);
        history.startNextRound(round);
      }
      case "step" -> addStep(in, history);
      case "event" -> {
        final String title = in.string(TITLE);
        final Object renderingData = readRenderingData(in);
        history.startEvent(title);
        if (renderingData != null) {
          history.setRenderingData(renderingData);
        }
      }
      case "child" ->
          history.addChildToEvent(new EventChild(in.string(TITLE), readRenderingData(in)));
      default -> throw new IllegalArgumentException("Unknown history node: " + in.string(NODE));
    }
  }

  /** Creates the units that are named and that the game doesn't have, eg: dead ones. */
  private @Nullable Object readRenderingData(final SaveFields in) {
    return refs.readAddingUnits(
        refsWithNewUnits -> RenderingData.read(in.get(RENDERING_DATA), refsWithNewUnits));
  }

  private static void addStep(final SaveFields in, final HistoryWriter history) {
    final String stepName = in.string("name");
    final String delegateName = in.string("delegate");
    final @Nullable String playerName = in.nameOrNull(RefKind.PLAYER, "player");
    final @Nullable GamePlayer player =
        playerName == null ? null : in.refs().getData().getPlayerList().getPlayerId(playerName);
    final String title = in.string(TITLE);
    final GameSequence sequence = in.refs().getData().getSequence();
    sequence.setRoundAndStep(
        sequence.getRound() - sequence.getRoundOffset(), stepName, title, player);
    history.startNextStep(stepName, delegateName, player, title);
  }
}
