package games.strategy.engine.posted.game;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.history.HistoryNode;
import games.strategy.engine.history.Round;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.engine.posted.game.pbem.PbemMessagePoster;
import games.strategy.triplea.delegate.GameStepPropertiesHelper;
import games.strategy.triplea.delegate.remote.IAbstractForumPosterDelegate;
import games.strategy.triplea.ui.ActionPanel;
import games.strategy.triplea.ui.TripleAFrame;
import games.strategy.triplea.ui.panels.map.MapPanel;
import javax.swing.SwingUtilities;
import org.triplea.swing.SwingAction;

abstract class AbstractForumPosterPanel extends ActionPanel {
  private static final long serialVersionUID = -5084680807785728744L;

  PlayerBridge playerBridge;
  PbemMessagePoster pbemMessagePoster;
  final ForumPosterComponent forumPosterComponent;
  private TripleAFrame tripleAFrame;
  private boolean doneWaitsForPost = false;

  AbstractForumPosterPanel(final GameData data, final MapPanel map) {
    super(data, map);
    forumPosterComponent = new ForumPosterComponent(data, this::performDone, getTitle());
  }

  private int getRound() {
    final Object[] pathFromRoot = getData().getHistory().getLastNode().getPath();
    for (final Object pathNode : pathFromRoot) {
      final HistoryNode curNode = (HistoryNode) pathNode;
      if (curNode instanceof Round) {
        return ((Round) curNode).getRoundNo();
      }
    }
    return 0;
  }

  @Override
  public void display(final GamePlayer gamePlayer) {
    super.display(gamePlayer);
    SwingUtilities.invokeLater(
        () ->
            actionLabel.setText(
                gamePlayer.getName() + " " + PbemMessagePoster.getDisplayTitle(getTitle())));
  }

  /**
   * Waits for a post that is under way, because the delegate records its outcome only until the
   * step ends.
   */
  @Override
  public final void performDone() {
    if (doneWaitsForPost) {
      return;
    }
    doneWaitsForPost = true;
    forumPosterComponent
        .getPosting()
        .thenRun(
            () ->
                SwingAction.invokeNowOrLater(
                    () -> {
                      doneWaitsForPost = false;
                      endStep();
                    }));
  }

  /** What happens on 'Done', unless the player changes their mind. */
  protected abstract void endStep();

  protected abstract boolean includeDetailsAndSummary();

  protected abstract boolean skipPosting();

  protected abstract String getTitle();

  public void waitForDone(final TripleAFrame frame, final PlayerBridge bridge) {
    tripleAFrame = frame;
    playerBridge = bridge;
    // Nothing to do if there are no PBEM messengers
    pbemMessagePoster =
        new PbemMessagePoster(getData(), getCurrentPlayer(), getRound(), getTitle());
    if (!pbemMessagePoster.hasMessengers()) {
      return;
    }
    if (skipPosting() || GameStepPropertiesHelper.isSkipPosting(getData())) {
      return;
    }

    final IAbstractForumPosterDelegate forumPosterDelegate =
        (IAbstractForumPosterDelegate) playerBridge.getRemoteDelegate();
    final boolean hasPosted = forumPosterDelegate.getHasPostedTurnSummary();

    SwingUtilities.invokeLater(
        () -> {
          removeAll();
          add(actionLabel);
          add(
              forumPosterComponent.layoutComponents(
                  pbemMessagePoster,
                  forumPosterDelegate,
                  tripleAFrame,
                  hasPosted,
                  includeDetailsAndSummary()));
          validate();
        });
    waitForRelease();
  }
}
