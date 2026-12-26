package games.strategy.triplea.delegate;

/** A step that a save can hold as a description instead of as a Java object. */
public interface DescribableStep extends IExecutable {
  StepDescription describe();
}
