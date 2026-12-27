package games.strategy.engine.message.json;

import static com.google.common.base.Preconditions.checkNotNull;

import java.io.Serializable;

/** A message indicating someone no longer has implementors for an end point. */
public record NoLongerHasEndPointImplementor(String endPointName) implements Serializable {
  public NoLongerHasEndPointImplementor {
    checkNotNull(endPointName);
  }
}
