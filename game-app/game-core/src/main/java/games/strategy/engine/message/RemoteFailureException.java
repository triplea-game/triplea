package games.strategy.engine.message;

/** Another node failed to handle a request. */
public class RemoteFailureException extends RuntimeException {
  private static final long serialVersionUID = 1476308205517725918L;

  public RemoteFailureException(final Throwable failure) {
    super(failure.getMessage(), failure);
  }

  /**
   * @param message Tells what the other node threw. The trace is in the log of that node.
   */
  public RemoteFailureException(final String message) {
    super(message);
  }
}
