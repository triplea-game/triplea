package games.strategy.engine.message.json;

import games.strategy.engine.message.GameMessage;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import lombok.Getter;

/**
 * The result of an invocation, as the caller or the called node has it. At most one of {@code
 * returnValue} or {@code exception} is non-null: the handler either returned a typed response
 * message (or null for fire-and-forget) or threw.
 */
@Getter
class TypedInvocationResult {
  @Nullable private final GameMessage returnValue;
  @Nullable private final Throwable exception;

  TypedInvocationResult(final @Nullable GameMessage returnValue) {
    this.returnValue = returnValue;
    exception = null;
  }

  TypedInvocationResult(final Throwable exception) {
    returnValue = null;
    this.exception = exception;
  }

  /** Runs a handler. Whatever it throws goes to the caller as the result. */
  static TypedInvocationResult of(final Supplier<GameMessage> handler) {
    try {
      return new TypedInvocationResult(handler.get());
    } catch (final Throwable t) {
      return new TypedInvocationResult(t);
    }
  }

  @Override
  public String toString() {
    final String exceptionMsg = (exception == null) ? "none" : exception.toString();
    return "Return value: '" + returnValue + "', exception: " + exceptionMsg;
  }
}
