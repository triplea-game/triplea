package games.strategy.engine.message.json;

import static com.google.common.base.Preconditions.checkArgument;
import static games.strategy.engine.message.RemoteMethodCallResults.EXCEPTION_ON_REMOTE;

import com.google.common.util.concurrent.MoreExecutors;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.GameMessenger;
import games.strategy.engine.message.IChannelSubscriber;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.RemoteNotFoundException;
import games.strategy.engine.message.unifiedmessenger.EndPoint;
import games.strategy.engine.message.unifiedmessenger.TypedMessageRegistry;
import games.strategy.net.IClientMessenger;
import games.strategy.net.IMessenger;
import games.strategy.net.INode;
import java.awt.EventQueue;
import java.io.Serializable;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.triplea.java.concurrency.AsyncRunner;

/** Sends messages as JSON, in the frames that {@link MessageFrames} writes and reads. */
@Slf4j
public class JsonMessenger implements GameMessenger {
  private static final ExecutorService threadPool = Executors.newFixedThreadPool(15);
  // the messenger we are based on
  private final IMessenger messenger;
  // lock on this for modifications to create or remove local end points
  private final Object endPointMutex = new Object();
  // maps String -> EndPoint
  // these are the end points that have local implementors
  private final Map<String, EndPoint> localEndPoints = new HashMap<>();
  // threads wait on these for the hub to return the results of an invocation
  // TODO: how do these get shutdown when we exit a game or close triplea?
  private final Map<UUID, CompletableFuture<SpokeInvocationResults>> pendingInvocations =
      new ConcurrentHashMap<>();

  /** Null as long as this node is connected to the host. */
  @Nullable private volatile Throwable connectionLoss;

  // only non null for the server
  private JsonMessengerHub hub;
  private final TypedMessageRegistry typedMessageRegistry;
  private final SenderCheck senderCheck;

  public JsonMessenger(
      final IMessenger messenger, final TypedMessageRegistry typedMessageRegistry) {
    this.messenger = messenger;
    this.typedMessageRegistry = typedMessageRegistry;
    senderCheck = new SenderCheck(messenger);
    this.messenger.addMessageListener(this::messageReceived);
    if (messenger instanceof IClientMessenger clientMessenger) {
      clientMessenger.addErrorListener(this::messengerInvalid);
    }
    if (this.messenger.isServer()) {
      hub = new JsonMessengerHub(this.messenger, this);
    }
  }

  @Override
  public OpenTurn openTurn(final INode player, final Collection<RemoteName> delegates) {
    return senderCheck.openTurn(player, delegates);
  }

  private void messengerInvalid(final Throwable cause) {
    connectionLoss = cause;
    pendingInvocations.values().forEach(pending -> pending.completeExceptionally(cause));
  }

  @Override
  public <R extends GameMessage> R invokeRemoteMessage(
      final INode receiver,
      final RemoteName remote,
      final GameMessage request,
      final GameMessageType<R> replyType) {
    if (EventQueue.isDispatchThread()) {
      log.info("Blocking network operation performed from EDT", new Exception());
    }
    final TypedInvocationResult result =
        receiver.equals(getLocalNode())
            ? invokeOnlyImplementor(remote.getName(), request)
            : invokeAndWaitRemote(receiver, remote.getName(), request, replyType);
    if (result.getException() != null) {
      throw new RuntimeException(EXCEPTION_ON_REMOTE, result.getException());
    }
    return replyType.getPayloadType().cast(result.getReturnValue());
  }

  private TypedInvocationResult invokeOnlyImplementor(
      final String endPointName, final GameMessage request) {
    final EndPoint local = findEndPoint(endPointName);
    final List<TypedInvocationResult> results =
        local == null ? List.of() : handle(request, local, local.takeANumber(), getLocalNode());
    if (results.isEmpty()) {
      return new TypedInvocationResult(new RemoteNotFoundException("Not found:" + endPointName));
    }
    if (results.size() > 1) {
      throw new IllegalStateException("Too many implementors, got back: " + results);
    }
    return results.get(0);
  }

  private @Nullable EndPoint findEndPoint(final String name) {
    synchronized (endPointMutex) {
      return localEndPoints.get(name);
    }
  }

  /** Runs the handler of the message with each implementor of the end point. */
  private List<TypedInvocationResult> handle(
      final GameMessage message, final EndPoint endPoint, final long number, final INode sender) {
    return endPoint.invokeLocal(
        implementor ->
            TypedInvocationResult.of(() -> typedMessageRegistry.handle(message, implementor)),
        number,
        sender);
  }

  private TypedInvocationResult invokeAndWaitRemote(
      final INode receiver,
      final String endPointName,
      final GameMessage request,
      final GameMessageType<?> replyType) {
    final UUID methodCallId = UUID.randomUUID();
    final CompletableFuture<SpokeInvocationResults> pending = new CompletableFuture<>();
    pendingInvocations.put(methodCallId, pending);
    try {
      // After the put, or a loss between the two would leave this call waiting
      final Throwable loss = connectionLoss;
      if (loss != null) {
        return new TypedInvocationResult(loss);
      }
      sendTo(receiver, new HubInvoke(methodCallId, endPointName, request.toEnvelope()));
      return readResults(pending.get(), endPointName, replyType);
    } catch (final ExecutionException e) {
      return new TypedInvocationResult(e.getCause());
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(
          "No results from remote call for remote name:"
              + endPointName
              + " with id:"
              + methodCallId);
    } finally {
      pendingInvocations.remove(methodCallId);
    }
  }

  /** The hub passes a message of the host on to any node, but that of a client only to the host. */
  private void sendTo(final INode receiver, final HubInvoke invoke) {
    if (hub != null) {
      hub.invoke(receiver, invoke, getLocalNode());
    } else {
      checkArgument(receiver.equals(messenger.getServerNode()), "Not the host: %s", receiver);
      messenger.send(invoke, receiver);
    }
  }

  private TypedInvocationResult readResults(
      final SpokeInvocationResults results,
      final String endPointName,
      final GameMessageType<?> replyType) {
    if (results.error() != null) {
      return new TypedInvocationResult(results.error().toException());
    }
    if (hub != null
        && results.reply() != null
        && results.reply().getLength() > SenderCheck.MAX_LENGTH_FROM_PLAYER) {
      log.info("Refused the reply of {}: Too long: {}", endPointName, results.reply().getLength());
      return new TypedInvocationResult(new MessageRefusedException("The reply is too long"));
    }
    try {
      return new TypedInvocationResult(
          results.reply() == null ? null : TypedMessageRegistry.read(results.reply(), replyType));
    } catch (final IllegalArgumentException e) {
      log.info("Refused the reply of {}: {}", endPointName, e.getMessage());
      return new TypedInvocationResult(new MessageRefusedException(e.getMessage()));
    }
  }

  @Override
  public void sendRemoteMessage(
      final INode client, final RemoteName remote, final GameMessage request) {
    sendTo(client, new HubInvoke(null, remote.getName(), request.toEnvelope()));
  }

  @Override
  public void sendChannelMessage(final RemoteName channel, final GameMessage message) {
    sendToOtherNodes(channel.getName(), () -> message);
    invokeOnThisNode(
        channel.getName(), (endPoint, number) -> handle(message, endPoint, number, getLocalNode()));
  }

  @Override
  @SuppressWarnings("unchecked")
  public <T extends IChannelSubscriber> void sendChannelMessage(
      final RemoteName channel, final Supplier<GameMessage> message, final Consumer<T> localCall) {
    sendToOtherNodes(channel.getName(), message);
    invokeOnThisNode(
        channel.getName(),
        (endPoint, number) ->
            endPoint.invokeLocal(
                subscriber ->
                    TypedInvocationResult.of(
                        () -> {
                          localCall.accept((T) subscriber);
                          return null;
                        }),
                number,
                getLocalNode()));
  }

  private void sendToOtherNodes(final String endPointName, final Supplier<GameMessage> message) {
    if (hub == null || hub.hasReceiversOtherThan(getLocalNode(), endPointName)) {
      send(
          new HubInvoke(null, endPointName, message.get().toEnvelope()), messenger.getServerNode());
    }
  }

  private void invokeOnThisNode(
      final String endPointName,
      final BiFunction<EndPoint, Long, List<TypedInvocationResult>> call) {
    final EndPoint endPoint = findEndPoint(endPointName);
    if (endPoint != null) {
      logExceptions(call.apply(endPoint, endPoint.takeANumber()), getLocalNode());
    }
  }

  /** For calls that nobody waits for, so that a failure doesn't go unnoticed. */
  private void logExceptions(final List<TypedInvocationResult> results, final INode sender) {
    for (final TypedInvocationResult r : results) {
      if (r.getException() == null) {
        continue;
      }
      if (sender.equals(getLocalNode()) || sender.equals(messenger.getServerNode())) {
        log.warn(
            "Remote method call exception: " + r.getException().getMessage(), r.getException());
      } else {
        // A warning would show a dialog for whatever another player's program gets wrong
        log.info("Failed to handle a call from {}", sender.getName(), r.getException());
      }
    }
  }

  @Override
  public void registerChannelSubscriber(final Object implementor, final RemoteName channelName) {
    if (!IChannelSubscriber.class.isAssignableFrom(channelName.getClazz())) {
      throw new IllegalStateException(channelName.getClazz() + " is not a channel subscriber");
    }
    addImplementor(channelName, implementor, true);
  }

  @Override
  public void unregisterChannelSubscriber(final Object implementor, final RemoteName channelName) {
    removeImplementor(channelName.getName(), implementor);
  }

  @Override
  public void holdBroadcasts(final RemoteName channelName, final INode node) {
    hub.holdMessages(channelName.getName(), node);
  }

  @Override
  public void discardHeldBroadcasts(final RemoteName channelName, final INode node) {
    hub.discardHeldMessages(channelName.getName(), node);
  }

  @Override
  public void dropBroadcasts(final RemoteName channelName, final Predicate<INode> sender) {
    hub.dropMessages(channelName.getName(), sender);
  }

  @Override
  public void registerRemote(final Object implementor, final RemoteName name) {
    addImplementor(name, implementor, false);
  }

  @Override
  public void registerSingleThreadedRemote(final Object implementor, final RemoteName name) {
    addImplementor(name, implementor, true);
  }

  @Override
  public void unregisterRemote(final String name) {
    final EndPoint endPoint = findEndPoint(name);
    if (endPoint != null && endPoint.hasSingleImplementor()) {
      removeImplementor(name, endPoint.getOnlyImplementor());
    }
  }

  private void addImplementor(
      final RemoteName endPointDescriptor, final Object implementor, final boolean singleThreaded) {
    if (!endPointDescriptor.getClazz().isAssignableFrom(implementor.getClass())) {
      throw new IllegalArgumentException(
          implementor + " does not implement " + endPointDescriptor.getClazz());
    }
    final String name = endPointDescriptor.getName();
    final boolean isNew;
    synchronized (endPointMutex) {
      isNew = !localEndPoints.containsKey(name);
      localEndPoints
          .computeIfAbsent(
              name,
              k ->
                  new EndPoint(
                      name,
                      endPointDescriptor.getClazz(),
                      singleThreaded,
                      // Calls that wait for an earlier one must not keep the threads from other end
                      // points
                      singleThreaded
                          ? MoreExecutors.newSequentialExecutor(threadPool)
                          : threadPool))
          .addImplementor(implementor);
    }
    // Last, because the hub can answer at once with calls it has held for the implementor
    if (isNew) {
      send(new HasEndPointImplementor(name), messenger.getServerNode());
    }
  }

  private INode getLocalNode() {
    return messenger.getLocalNode();
  }

  private void removeImplementor(final String name, final Object implementor) {
    synchronized (endPointMutex) {
      final EndPoint endPoint = localEndPoints.get(name);
      if (endPoint == null) {
        throw new IllegalStateException("No end point for: " + name);
      }
      final boolean noneLeft = endPoint.removeImplementor(implementor);
      if (noneLeft) {
        localEndPoints.remove(name);
        send(new NoLongerHasEndPointImplementor(name), messenger.getServerNode());
      }
    }
  }

  private void send(final Serializable msg, final INode to) {
    if (messenger.getLocalNode().equals(to)) {
      hub.messageReceived(msg, getLocalNode());
    } else {
      messenger.send(msg, to);
    }
  }

  /**
   * Invoked when a message is received from a node (either a remote client or the server itself).
   */
  void messageReceived(final Serializable msg, final INode from) {
    if (!(msg instanceof SpokeInvoke) && !(msg instanceof SpokeInvocationResults)) {
      return;
    }
    if (!from.equals(messenger.getServerNode())) {
      log.info(
          "Refused a {} from {}: Only the host may send this",
          msg.getClass().getSimpleName(),
          from.getName());
      return;
    }
    if (msg instanceof SpokeInvoke invoke) {
      final EndPoint local = findEndPoint(invoke.endPointName());
      // something a bit strange here, it may be the case that the end point was deleted locally
      // regardless, the other side is expecting our reply
      if (local == null) {
        reply(
            invoke,
            new TypedInvocationResult(
                new RemoteNotFoundException(
                    "No implementors for " + describe(invoke) + ", inode: " + from)),
            from);
        return;
      }
      processMessage(local, invoke, from);
    } else if (msg
        instanceof
        SpokeInvocationResults spokeInvocationResults) { // a remote machine is returning results
      final CompletableFuture<SpokeInvocationResults> pending =
          pendingInvocations.get(spokeInvocationResults.methodCallId());
      if (pending == null) {
        log.info("Nobody waits for the results of {}", spokeInvocationResults.methodCallId());
      } else {
        pending.complete(spokeInvocationResults);
      }
    }
  }

  private void processMessage(final EndPoint local, final SpokeInvoke invoke, final INode from) {
    final INode invoker;
    final Runnable onHandled;
    try {
      invoker = invoke.invoker().toNode();
      onHandled =
          senderCheck.admit(
              typedMessageRegistry.typeOf(invoke.message()),
              invoke.message().getLength(),
              invoker,
              invoke.endPointName());
    } catch (final IllegalArgumentException | MessageRefusedException e) {
      refuse(invoke, e, from);
      return;
    }
    final GameMessage message;
    try {
      message = typedMessageRegistry.read(invoke.message());
    } catch (final IllegalArgumentException e) {
      onHandled.run();
      refuse(invoke, e, from);
      return;
    }
    // very important
    // we are guaranteed that here messages will be read in the same order that they are sent from
    // the client
    // however, once we delegate to the thread pool, there is no guarantee that the thread pool
    // task will run before
    // we get the next message notification
    // get the number for the invocation here
    final long methodRunNumber = local.takeANumber();
    try {
      typedMessageRegistry.runArrivalAction(message);
    } catch (final RuntimeException e) {
      // The handler fails for the same reason, and the caller learns of that
      log.info("Failed to prepare for " + describe(invoke), e);
    }
    // we don't want to block the message thread, only one thread is
    // reading messages per connection, so run with out thread pool
    AsyncRunner.runAsync(
            () -> {
              final List<TypedInvocationResult> results;
              try {
                results = handle(message, local, methodRunNumber, invoker);
              } finally {
                onHandled.run();
              }
              if (invoke.needsReply()) {
                final TypedInvocationResult result;
                if (results.size() == 1) {
                  result = results.get(0);
                } else {
                  result =
                      new TypedInvocationResult(
                          new IllegalStateException(
                              String.format(
                                  "Invalid result count '%d' for end point '%s'",
                                  results.size(), local)));
                }
                if (result.getException() != null) {
                  // The caller only gets a text
                  log.info("Failed to answer " + describe(invoke), result.getException());
                }
                reply(invoke, result, from);
              } else {
                logExceptions(results, invoker);
              }
            },
            local.getExecutor())
        .exceptionally(
            throwable -> {
              log.error("Exception during execution of client request", throwable);
              try {
                reply(invoke, new TypedInvocationResult(throwable), from);
              } catch (final RuntimeException e) {
                log.error("Exception while sending exception to client", throwable);
              }
            });
  }

  private void refuse(final SpokeInvoke invoke, final Exception reason, final INode from) {
    // Not a warning, which would show a dialog to the player
    log.info(
        "Refused {} from {}: {}", describe(invoke), invoke.invoker().name(), reason.getMessage());
    reply(invoke, new TypedInvocationResult(reason), from);
  }

  private void reply(final SpokeInvoke invoke, final TypedInvocationResult result, final INode to) {
    if (invoke.needsReply()) {
      send(HubInvocationResults.of(invoke.methodCallId(), result), to);
    }
  }

  /** Without the content of the message, which can be a whole game. */
  private static String describe(final SpokeInvoke invoke) {
    return StringUtils.truncate(invoke.message().getMessageTypeId(), 100)
        + " for "
        + invoke.endPointName();
  }

  @Override
  public String toString() {
    return "Server: " + messenger.isServer() + " EndPoints: " + localEndPoints;
  }
}
