package games.strategy.engine.message.json;

import games.strategy.engine.message.ConnectionLostException;
import games.strategy.engine.message.RemoteNotFoundException;
import games.strategy.engine.message.wire.NodeData;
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
import lombok.extern.slf4j.Slf4j;
import org.triplea.java.StringUtils;

/** The hub node in a spoke-hub messaging architecture. */
@Slf4j
class JsonMessengerHub implements IMessageListener, IConnectionChangeListener {
  /**
   * What a client may send to everyone, in characters. The host passes it on to each other client,
   * and clients only have chat lines for everyone.
   */
  private static final int MAX_BROADCAST_LENGTH_FROM_CLIENT = 10_000;

  private final JsonMessenger localMessenger;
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

  public JsonMessengerHub(final IMessenger messenger, final JsonMessenger localMessenger) {
    this.messenger = messenger;
    this.localMessenger = localMessenger;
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
      localMessenger.messageReceived(msg, messenger.getLocalNode());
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
            endPoints.computeIfAbsent(hasEndPoint.endPointName(), k -> new ArrayList<>());
        if (nodes.contains(from)) {
          log.info(
              "{} implements {} already", from.getName(), describe(hasEndPoint.endPointName()));
          return;
        }
        // send these before any other thread can see the node and send it something newer
        takeHeldMessages(hasEndPoint.endPointName(), from).forEach(Runnable::run);
        nodes.add(from);
      }
    } else if (msg instanceof NoLongerHasEndPointImplementor) {
      synchronized (endPointMutex) {
        final NoLongerHasEndPointImplementor hasEndPoint = (NoLongerHasEndPointImplementor) msg;
        final Collection<INode> nodes = endPoints.get(hasEndPoint.endPointName());
        if (nodes != null) {
          nodes.remove(from);
          if (nodes.isEmpty()) {
            endPoints.remove(hasEndPoint.endPointName());
          }
        }
      }
    } else if (msg instanceof HubInvoke) {
      final HubInvoke invoke = (HubInvoke) msg;
      final Predicate<INode> dropped = droppedSenders.get(invoke.endPointName());
      if (dropped != null && dropped.test(from)) {
        return;
      }
      if (invoke.needsReply()) {
        // Clients only have something to ask of the host
        invoke(messenger.getLocalNode(), invoke, from);
      } else if (from.equals(messenger.getLocalNode())
          || invoke.length() <= MAX_BROADCAST_LENGTH_FROM_CLIENT) {
        broadcast(invoke, from);
      } else {
        log.info("Refused a broadcast of {}: Too long: {}", from.getName(), invoke.length());
      }
    } else if (msg instanceof HubInvocationResults) {
      final HubInvocationResults results = (HubInvocationResults) msg;
      results(results, from);
    }
  }

  private void broadcast(final HubInvoke invoke, final INode from) {
    final Collection<INode> receivers = new ArrayList<>();
    synchronized (endPointMutex) {
      receivers.addAll(endPoints.getOrDefault(invoke.endPointName(), List.of()));
      heldMessages
          .getOrDefault(invoke.endPointName(), Map.of())
          .forEach(
              (node, messages) ->
                  messages.add(messenger.prepareSend(toSpokeInvoke(invoke, from), node)));
    }
    // the node will already have routed messages to local invokers
    receivers.remove(from);
    for (final INode node : receivers) {
      send(toSpokeInvoke(invoke, from), node);
    }
  }

  /** Passes a message on to the node that it is for, which must implement the end point. */
  public void invoke(final INode receiver, final HubInvoke invoke, final INode from) {
    try {
      startInvocation(receiver, invoke, from);
    } catch (final RemoteNotFoundException | MessageRefusedException e) {
      log.info("Refused a request of {}: {}", from.getName(), e.getMessage());
      if (invoke.needsReply()) {
        send(new SpokeInvocationResults(invoke.methodCallId(), null, RemoteError.of(e)), from);
      }
      return;
    }
    send(toSpokeInvoke(invoke, from), receiver);
  }

  private void startInvocation(final INode receiver, final HubInvoke invoke, final INode from)
      throws RemoteNotFoundException, MessageRefusedException {
    // Under the lock, so that the invocation can't be missed when the connection to the node is
    // lost
    synchronized (endPointMutex) {
      if (!endPoints.getOrDefault(invoke.endPointName(), List.of()).contains(receiver)) {
        throw new RemoteNotFoundException(
            "Not found:" + describe(invoke.endPointName()) + " on " + receiver.getName());
      }
      // The caller chose the ID
      if (invoke.needsReply()
          && invocations.putIfAbsent(
                  invoke.methodCallId(),
                  new InvocationInProgress(invoke.methodCallId(), receiver, from))
              != null) {
        throw new MessageRefusedException("A request with the same ID has not been answered yet");
      }
    }
  }

  /** Any node can send any name, and some are quoted in an answer. */
  private static String describe(final String endPointName) {
    return StringUtils.truncate(endPointName, 200);
  }

  private void results(final HubInvocationResults results, final INode from) {
    final InvocationInProgress invocation = invocations.get(results.methodCallId());
    if (invocation == null || !invocation.waitingOn().equals(from)) {
      log.info("Refused a reply from {}: Nobody asked for it", from.getName());
      return;
    }
    send(
        new SpokeInvocationResults(results.methodCallId(), results.reply(), results.error()),
        invocation.caller());
    // Not before, as a reply that is too long to send is followed by an error for the same caller
    invocations.remove(results.methodCallId(), invocation);
  }

  /** Whether a broadcast to the end point would be sent, or held, for a node other than this. */
  public boolean hasReceiversOtherThan(final INode node, final String endPointName) {
    synchronized (endPointMutex) {
      return heldMessages.containsKey(endPointName)
          || endPoints.getOrDefault(endPointName, List.of()).stream()
              .anyMatch(receiver -> !receiver.equals(node));
    }
  }

  private static SpokeInvoke toSpokeInvoke(final HubInvoke hubInvoke, final INode from) {
    return new SpokeInvoke(
        hubInvoke.methodCallId(), hubInvoke.endPointName(), hubInvoke.message(), NodeData.of(from));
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
      if (invocation.waitingOn().equals(to)) {
        final TypedInvocationResult results =
            new TypedInvocationResult(
                new ConnectionLostException("Connection to " + to.getName() + " lost"));
        final HubInvocationResults hubResults =
            HubInvocationResults.of(invocation.methodCallId(), results);
        results(hubResults, to);
      }
    }
  }
}
