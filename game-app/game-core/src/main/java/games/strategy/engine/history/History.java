package games.strategy.engine.history;

import com.google.common.base.Preconditions;
import games.strategy.engine.data.Change;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import java.io.Serial;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.MutableTreeNode;
import javax.swing.tree.TreeNode;
import org.triplea.thread.EventThreadChecks;

/// A history of the game.
///
/// The history is stored as a tree with the following structure:
///
/// Root → Round → Step → Event → Child
///
/// - **Round**: The current round in the game, for example, 1, 2, or 3.
/// - **Step**: The current game step, for example, "Britain Combat Move".
/// - **Event**: An event that occurred during the game, for example, "Russia buys 8 infantry".
public class History extends DefaultTreeModel {
  @Serial private static final long serialVersionUID = -1769876896869L;

  private final HistoryWriter writer = new HistoryWriter(this);
  private final List<Change> changes = new ArrayList<>();
  private final GameData gameData;
  private HistoryView panel;
  // Index which will come next in history from where we are. Only valid if seekingEnabled is true.
  private int nextChangeIndex;
  // The node we are looking at. Only valid if seekingEnabled is true.
  private HistoryNode viewedNode;
  // Volatile, and set after viewedNode: the thread that draws the map reads both at any time.
  private volatile boolean seekingEnabled = false;

  public History(final GameData data) {
    super(new RootHistoryNode("Game History"));
    gameData = data;
  }

  /// Marks this history, copied along with its game data, as being at the same point as
  /// {@code original}. Its nodes and changes must stay its own: changes refer to the units and
  /// attachments of the game data they were copied with.
  public void copyPositionFrom(final History original) {
    nextChangeIndex = original.nextChangeIndex;
  }

  private void assertCorrectThread() {
    if (gameData.areChangesOnlyInSwingEventThread()) {
      EventThreadChecks.ensureOnEventDispatchThread();
    }
  }

  public HistoryWriter getHistoryWriter() {
    return writer;
  }

  public HistoryNode enableSeeking(final HistoryView panel) {
    Preconditions.checkState(!seekingEnabled);
    this.panel = panel;
    nextChangeIndex = changes.size();
    viewedNode = getLastNode();
    seekingEnabled = true;
    gotoNode(viewedNode);
    return viewedNode;
  }

  public void goToEnd() {
    if (panel != null) {
      panel.goToEnd();
    }
  }

  public HistoryNode getLastNode() {
    assertCorrectThread();
    return getLastChildInternal((HistoryNode) getRoot());
  }

  private HistoryNode getLastChildInternal(final HistoryNode node) {
    if (node.getChildCount() == 0) {
      return node;
    }
    return getLastChildInternal((HistoryNode) node.getLastChild());
  }

  private int getNextChangeIndexAfter(final HistoryNode node) {
    int changeEndIndex;
    if (node == getRoot()) {
      changeEndIndex = 0;
    } else if (node instanceof Event event) {
      changeEndIndex = event.getNextChangeIndexAfter();
    } else if (node instanceof EventChild eventChild) {
      changeEndIndex = ((Event) eventChild.getParent()).getNextChangeIndexAfter();
    } else if (node instanceof IndexedHistoryNode indexedHistoryNode) {
      changeEndIndex = indexedHistoryNode.getNextChangeIndexAfter();
      // If this node is still current, or comes from an old save game where we didn't set it, get
      // the last change index from its last child node.
      if (changeEndIndex == -1 && indexedHistoryNode.getChildCount() > 0) {
        changeEndIndex = getNextChangeIndexAfter((HistoryNode) indexedHistoryNode.getLastChild());
      }
    } else {
      changeEndIndex = 0;
    }
    if (changeEndIndex == -1) {
      return changes.size();
    }
    return changeEndIndex;
  }

  private Change getDeltaTo(int newNextChangeIndex) {
    int fromIndexIncluding = Math.min(nextChangeIndex, newNextChangeIndex);
    int toIndexExcluding = Math.max(nextChangeIndex, newNextChangeIndex);
    final List<Change> deltaChanges = changes.subList(fromIndexIncluding, toIndexExcluding);
    final Change compositeChange = new CompositeChange(deltaChanges);
    return (newNextChangeIndex >= nextChangeIndex) ? compositeChange : compositeChange.invert();
  }

  /// Changes the game state to reflect the historical state at {@code node}.
  public synchronized void gotoNode(final HistoryNode node) {
    assertCorrectThread();
    Preconditions.checkNotNull(node);
    Preconditions.checkState(seekingEnabled);
    try (GameData.Unlocker ignored = gameData.acquireWriteLock()) {
      final int nodeNextChangeIndex = getNextChangeIndexAfter(node);
      if (nodeNextChangeIndex != nextChangeIndex) {
        gameData.performChange(getDeltaTo(nodeNextChangeIndex));
        nextChangeIndex = nodeNextChangeIndex;
      }
      viewedNode = node;
    }
  }

  /// Changes the game state to the start of {@code node} or, if it has no children, to right after
  /// it. This keeps chronological order when moving through all nodes one by one.
  public synchronized void gotoStartOfNode(final HistoryNode node) {
    gotoNode(getNearestLeafAtOrBefore(node).orElse((HistoryNode) getRoot()));
    viewedNode = node;
  }

  /// Runs {@code action} with the game state as it was when {@code node} was added, then restores
  /// the current state. For nodes other than an {@link EventChild}, runs it on the current state.
  ///
  /// The game data really changes while {@code action} runs, so it must read what it needs before
  /// returning, and must not change the game data itself. Requires seeking to be enabled.
  public synchronized void runAtTimeOf(final HistoryNode node, final Runnable action) {
    assertCorrectThread();
    if (!(node instanceof EventChild child)) {
      action.run();
      return;
    }
    try (GameData.Unlocker ignored = gameData.acquireWriteLock()) {
      final Change delta = getDeltaTo(child.getChangeIndex());
      gameData.performChange(delta);
      try {
        action.run();
      } finally {
        gameData.performChange(delta.invert());
      }
    }
  }

  /// Changes the game state to reflect the historical state at {@code removeAfterNode}, and then
  /// removes all changes that occurred after this node.
  ///
  /// A round or step that has children stays, without them, at the state it started with. An event
  /// that has children counts as not yet happened, so it stays only if it changed nothing. The node
  /// may belong to the history this one was copied from.
  public synchronized void removeAllHistoryAfterNode(final HistoryNode removeAfterNode) {
    assertCorrectThread();
    final HistoryNode lastNode =
        removeAfterNode.isRoot() && !removeAfterNode.isLeaf()
            ? (HistoryNode) removeAfterNode.getFirstChild()
            : removeAfterNode;
    final int cutIndex =
        lastNode instanceof IndexedHistoryNode indexedNode && !lastNode.isLeaf()
            ? indexedNode.getChangeStartIndex()
            : getNextChangeIndexAfter(lastNode);
    final Set<TreeNode> nodesToKeep = getNodesToKeepAtCut(lastNode, cutIndex);
    try (GameData.Unlocker ignored = gameData.acquireWriteLock()) {
      gameData.performChange(getDeltaTo(cutIndex));
      nextChangeIndex = cutIndex;
      if (changes.size() > nextChangeIndex) {
        changes.subList(nextChangeIndex, changes.size()).clear();
      }
      final List<HistoryNode> nodesToRemove =
          collectNodesFromChange((HistoryNode) getRoot(), nextChangeIndex, nodesToKeep);
      removeNodesFromTheirParents(nodesToRemove);
      // removeAfterNode can belong to the history this one was copied from
      viewedNode = getLastChildInternal((HistoryNode) getRoot());
      seekingEnabled = true;
    }
  }

  /// Returns the nodes of this history that start at {@code cutIndex} and come no later than {@code
  /// lastNode}. Only their order tells, as nodes without changes share their start index with the
  /// nodes after them. They are counted from that index on, not from the root, because a copy can
  /// have extra nodes: reading a history adds an event for a change made outside of any.
  private Set<TreeNode> getNodesToKeepAtCut(final HistoryNode lastNode, final int cutIndex) {
    final boolean isUndone =
        lastNode instanceof Event && getNextChangeIndexAfter(lastNode) > cutIndex;
    final List<TreeNode> nodes =
        Collections.list(((HistoryNode) lastNode.getRoot()).preorderEnumeration());
    final long countToKeep =
        nodes.subList(0, nodes.indexOf(lastNode) + (isUndone ? 0 : 1)).stream()
            .filter(node -> startsAt(node, cutIndex))
            .count();
    return Collections.list(((HistoryNode) getRoot()).preorderEnumeration()).stream()
        .filter(node -> startsAt(node, cutIndex))
        .limit(countToKeep)
        .collect(Collectors.toSet());
  }

  private static boolean startsAt(final TreeNode node, final int changeIndex) {
    return node instanceof IndexedHistoryNode indexedNode
        && indexedNode.getChangeStartIndex() == changeIndex;
  }

  private List<HistoryNode> collectNodesFromChange(
      HistoryNode startNode, int startChangeIndexToCollect, Set<TreeNode> nodesToKeep) {
    final List<HistoryNode> nodesAfter = new ArrayList<>();

    Iterator<TreeNode> subNodeIterator = startNode.children().asIterator();
    while (subNodeIterator.hasNext()) {
      if (subNodeIterator.next() instanceof IndexedHistoryNode subIndexNode) {
        if (subIndexNode.getChangeStartIndex() >= startChangeIndexToCollect
            && !nodesToKeep.contains(subIndexNode)) {
          nodesAfter.add(subIndexNode);
          continue;
        }
        nodesAfter.addAll(
            collectNodesFromChange(subIndexNode, startChangeIndexToCollect, nodesToKeep));
      }
    }

    return nodesAfter;
  }

  /// Mass remove nodes similar to {@link DefaultTreeModel#removeNodeFromParent(MutableTreeNode)}.
  ///
  /// @param nodesToRemove List of nodes to be removed (without any of their subnodes)
  private void removeNodesFromTheirParents(List<HistoryNode> nodesToRemove) {

    final Map<MutableTreeNode, List<HistoryNode>> nodesByParent =
        nodesToRemove.stream()
            .collect(
                Collectors.groupingBy(
                    node -> (MutableTreeNode) node.getParent(),
                    LinkedHashMap::new,
                    Collectors.toList()));

    nodesByParent.forEach(
        (parent, childNodes) -> {
          final int countChildNodes = childNodes.size();
          int[] childIndices = new int[countChildNodes];
          Object[] removedArray = new Object[countChildNodes];
          for (int currentIndex = 0; currentIndex < countChildNodes; ++currentIndex) {
            HistoryNode historyNode = childNodes.get(currentIndex);
            childIndices[currentIndex] = parent.getIndex(historyNode);
            removedArray[currentIndex] = historyNode;
          }
          for (int i = childIndices.length - 1; i >= 0; i--) {
            parent.remove(childIndices[i]);
          }
          nodesWereRemoved(parent, childIndices, removedArray);
        });
  }

  /// Returns the current player, accounting for the fact that we may be looking at a previous node
  /// in history, unlike {@code data.getSequence().getStep().getPlayerId()}.
  public Optional<GamePlayer> getCurrentPlayer() {
    // The game thread adds and removes nodes under the write lock while the UI calls this.
    try (GameData.Unlocker ignored = gameData.acquireReadLock()) {
      final HistoryNode node =
          seekingEnabled ? viewedNode : getLastChildInternal((HistoryNode) getRoot());
      return getStep(node).flatMap(Step::getPlayerId);
    }
  }

  /// Returns the step that {@code node} belongs to. For a round or the root, that is its first
  /// step, or the step before it if it has none yet.
  private static Optional<Step> getStep(final HistoryNode node) {
    for (TreeNode ancestor = node; ancestor != null; ancestor = ancestor.getParent()) {
      if (ancestor instanceof Step step) {
        return Optional.of(step);
      }
    }
    if (node.isLeaf()) {
      return Optional.ofNullable((HistoryNode) node.getPreviousLeaf()).flatMap(History::getStep);
    }
    return getStep((HistoryNode) node.getFirstChild());
  }

  public Optional<HistoryNode> getNearestLeafAtOrBefore(HistoryNode node) {
    if (node.isLeaf()) {
      return Optional.of(node);
    }
    return Optional.ofNullable((HistoryNode) node.getPreviousLeaf());
  }

  synchronized void changeAdded(final Change change) {
    changes.add(change);
    if (seekingEnabled && nextChangeIndex == changes.size() - 1) {
      gameData.performChange(change);
      nextChangeIndex = changes.size();
    }
  }

  /// Returns this history with everything that only older releases recorded as it is recorded now,
  /// so that it can be saved as text. An old record can leave out what the game tells at its time.
  /// So the game, which must be at the end of the history, goes back to the start and to the end
  /// again.
  public History modernize() {
    final List<SerializationWriter> records = getRecords();
    for (int i = records.size() - 1; i >= 0; i--) {
      records.set(i, modernizeAndUndo(records.get(i)));
    }
    final History modern = new History(gameData);
    records.forEach(record -> record.write(modern.writer));
    gameData.performChange(new CompositeChange(modern.changes));
    return modern;
  }

  private SerializationWriter modernizeAndUndo(final SerializationWriter record) {
    return switch (record) {
      case ChangeSerializationWriter change ->
          new ChangeSerializationWriter(modernizeAndUndo(change.getChange()));
      // can be the player's own list of units, which the game goes on changing
      case EventHistorySerializer event
          when event.getRenderingData() instanceof Collection<?> units ->
          new EventHistorySerializer(event.getEventName(), List.copyOf(units));
      default -> record;
    };
  }

  private Change modernizeAndUndo(final Change change) {
    if (change instanceof CompositeChange composite) {
      final List<Change> parts = new ArrayList<>(composite.getChanges());
      for (int i = parts.size() - 1; i >= 0; i--) {
        parts.set(i, modernizeAndUndo(parts.get(i)));
      }
      return new CompositeChange(parts);
    }
    final Change modern = change.modernize(gameData);
    gameData.performChange(modern.invert());
    return modern;
  }

  /// Returns the nodes and changes in an order in which adding them gives this history again.
  public List<SerializationWriter> getRecords() {
    return new SerializedHistory(this, gameData, changes).getWriters();
  }

  private Object writeReplace() {
    return new SerializedHistory(this, gameData, changes);
  }

  boolean isSeekingEnabled() {
    return seekingEnabled;
  }

  int getNextNewChangeIndex() {
    return changes.size();
  }

  GameData getGameData() {
    return gameData;
  }
}
