package games.strategy.engine.message;

import games.strategy.engine.message.unifiedmessenger.HasEndPointImplementor;
import games.strategy.engine.message.unifiedmessenger.NoLongerHasEndPointImplementor;
import games.strategy.engine.message.unifiedmessenger.UnifiedMessenger;
import games.strategy.net.IConnectionChangeListener;
import games.strategy.net.IMessageListener;
import games.strategy.net.IMessenger;
import games.strategy.net.INode;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.triplea.java.collections.CollectionUtils;

/** The hub node in a spoke-hub messaging architecture. */
public class UnifiedMessengerHub implements IMessageListener, IConnectionChangeListener {
  private final UnifiedMessenger localUnified;
  // the messenger we are based on
  private final IMessenger messenger;
  // maps end points to a list of nodes with implementors
  private final Map<String, Collection<INode>> endPoints = new HashMap<>();
  // maps end points to the messages held for nodes that have yet to add an implementor
  private final Map<String, Map<INode, List<Runnable>>> heldMessages = new HashMap<>();
  // maps end points to the senders whose messages are dropped
  private final Map<String, Predicate<INode>> droppedSenders = new ConcurrentHashMap<>();
  // changes to the end points or held messages, or reads to them, should be made only while holding
  // this lock
  private final Object endPointMutex = new Object();
  // the invocations that are currently in progress
  private final Map<UUID, InvocationInProgress> invocations = new ConcurrentHashMap<>();

  public UnifiedMessengerHub(final IMessenger messenger, final UnifiedMessenger localUnified) {
    this.messenger = messenger;
    this.localUnified = localUnified;
    this.messenger.addMessageListener(this);
    this.messenger.addConnectionChangeListener(this);
  }

  /**
   * Keeps every later broadcast to the end point for the node, and sends them all, in order, once
   * the node adds an implementor. Without this, a node misses what is broadcast before then.
   */
  public void holdMessages(final String endPointName, final INode node) {
    synchronized (endPointMutex) {
      heldMessages.computeIfAbsent(endPointName, k -> new HashMap<>()).put(node, new ArrayList<>());
    }
  }

  /** Drops every broadcast to the end point that comes from a matching node. */
  public void dropMessages(final String endPointName, final Predicate<INode> sender) {
    droppedSenders.put(endPointName, sender);
  }

  /** Discards the messages held for the node, if it has not added an implementor by now. */
  public void discardHeldMessages(final String endPointName, final INode node) {
    synchronized (endPointMutex) {
      takeHeldMessages(endPointName, node);
    }
  }

  private List<Runnable> takeHeldMessages(final String endPointName, final INode node) {
    final Map<INode, List<Runnable>> held = heldMessages.getOrDefault(endPointName, Map.of());
    final List<Runnable> messages = held.containsKey(node) ? held.remove(node) : List.of();
    if (held.isEmpty()) {
      heldMessages.remove(endPointName);
    }
    return messages;
  }

  private void send(final Serializable msg, final INode to) {
    if (messenger.getLocalNode().equals(to)) {
      localUnified.messageReceived(msg, messenger.getLocalNode());
    } else {
      messenger.send(msg, to);
    }
  }

  @Override
  public void messageReceived(final Serializable msg, final INode from) {
    if (msg instanceof HasEndPointImplementor) {
      synchronized (endPointMutex) {
        final HasEndPointImplementor hasEndPoint = (HasEndPointImplementor) msg;
        final Collection<INode> nodes =
            endPoints.computeIfAbsent(hasEndPoint.endPointName, k -> new ArrayList<>());
        if (nodes.contains(from)) {
          throw new IllegalStateException(
              "Already contained, new"
                  + from
                  + " existing, "
                  + nodes
                  + " name "
                  + hasEndPoint.endPointName);
        }
        // send these before any other thread can see the node and send it something newer
        takeHeldMessages(hasEndPoint.endPointName, from).forEach(Runnable::run);
        nodes.add(from);
      }
    } else if (msg instanceof NoLongerHasEndPointImplementor) {
      synchronized (endPointMutex) {
        final NoLongerHasEndPointImplementor hasEndPoint = (NoLongerHasEndPointImplementor) msg;
        final Collection<INode> nodes = endPoints.get(hasEndPoint.endPointName);
        if (nodes != null) {
          if (!nodes.remove(from)) {
            throw new IllegalStateException("Not removed!");
          }
          if (nodes.isEmpty()) {
            endPoints.remove(hasEndPoint.endPointName);
          }
        }
      }
    } else if (msg instanceof HubInvoke) {
      final HubInvoke invoke = (HubInvoke) msg;
      final Predicate<INode> dropped = droppedSenders.get(invoke.call.getRemoteName());
      if (dropped != null && dropped.test(from)) {
        return;
      }
      final Collection<INode> endPointCols = new ArrayList<>();
      synchronized (endPointMutex) {
        if (endPoints.containsKey(invoke.call.getRemoteName())) {
          endPointCols.addAll(endPoints.get(invoke.call.getRemoteName()));
        }
        heldMessages
            .getOrDefault(invoke.call.getRemoteName(), Map.of())
            .forEach(
                (node, messages) ->
                    messages.add(messenger.prepareSend(toSpokeInvoke(invoke, from), node)));
      }
      // the node will already have routed messages to local invokers
      endPointCols.remove(from);
      if (endPointCols.isEmpty()) {
        if (invoke.needReturnValues) {
          final RemoteMethodCallResults results =
              new RemoteMethodCallResults(
                  new RemoteNotFoundException(
                      "Not found:"
                          + invoke.call.getRemoteName()
                          + ", endpoints available: "
                          + endPoints.keySet()));
          send(new SpokeInvocationResults(results, invoke.methodCallId), from);
        }
        // no end points, this is ok, we are a channel with no implementors
      } else {
        invoke(invoke, endPointCols, from);
      }
    } else if (msg instanceof HubInvocationResults) {
      final HubInvocationResults results = (HubInvocationResults) msg;
      results(results, from);
    }
  }

  private void results(final HubInvocationResults results, final INode from) {
    final UUID methodId = results.methodCallId;
    final InvocationInProgress invocationInProgress = invocations.get(methodId);
    invocationInProgress.process(results, from);
    invocations.remove(methodId);
    if (invocationInProgress.shouldSendResults()) {
      sendResultsToCaller(methodId, invocationInProgress);
    }
  }

  private void sendResultsToCaller(
      final UUID methodId, final InvocationInProgress invocationInProgress) {
    final RemoteMethodCallResults result = invocationInProgress.getResults();
    final INode caller = invocationInProgress.getCaller();
    final SpokeInvocationResults spokeResults = new SpokeInvocationResults(result, methodId);
    send(spokeResults, caller);
  }

  private void invoke(final HubInvoke hubInvoke, final Collection<INode> remote, final INode from) {
    if (hubInvoke.needReturnValues) {
      if (remote.size() != 1) {
        throw new IllegalStateException(
            "Too many nodes: " + remote + " for remote name " + hubInvoke.call);
      }
      final InvocationInProgress invocationInProgress =
          new InvocationInProgress(CollectionUtils.getAny(remote), hubInvoke, from);
      invocations.put(hubInvoke.methodCallId, invocationInProgress);
    }
    // invoke remotely
    final SpokeInvoke invoke = toSpokeInvoke(hubInvoke, from);
    for (final INode node : remote) {
      send(invoke, node);
    }
  }

  private static SpokeInvoke toSpokeInvoke(final HubInvoke hubInvoke, final INode from) {
    return new SpokeInvoke(
        hubInvoke.methodCallId, hubInvoke.needReturnValues, hubInvoke.call, from);
  }

  public boolean hasImplementors(final String endPointName) {
    synchronized (endPointMutex) {
      return endPoints.containsKey(endPointName) && !endPoints.get(endPointName).isEmpty();
    }
  }

  @Override
  public void connectionAdded(final INode to) {}

  @Override
  public void connectionRemoved(final INode to) {
    // we lost a connection to a node
    // any pending results should return
    synchronized (endPointMutex) {
      for (final Collection<INode> nodes : endPoints.values()) {
        nodes.remove(to);
      }
      List.copyOf(heldMessages.keySet()).forEach(name -> takeHeldMessages(name, to));
    }
    for (final InvocationInProgress invocation : invocations.values()) {
      if (invocation.isWaitingOn(to)) {
        final RemoteMethodCallResults results =
            new RemoteMethodCallResults(
                new ConnectionLostException("Connection to " + to.getName() + " lost"));
        final HubInvocationResults hubResults =
            new HubInvocationResults(results, invocation.getMethodCallId());
        results(hubResults, to);
      }
    }
  }
}
