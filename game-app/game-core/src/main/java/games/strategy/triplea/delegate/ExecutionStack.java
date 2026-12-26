package games.strategy.triplea.delegate;

import games.strategy.engine.delegate.IDelegateBridge;
import java.io.Serializable;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Utility for tracking a sequence of executables.
 *
 * <p>It works like this: We pop the top of the stack, store it in current, then execute it. While
 * executing the current element, the current element can push more execution items onto the stack.
 *
 * <p>After execution has finished, we pop the next item, and execute it, repeating till nothing is
 * left to execute.
 *
 * <p>If an exception occurs during execution, we retain a reference to the current item. When we
 * start executing again, we first push current onto the stack. In this way, an item may execute
 * more than once. An IExecutable should be aware of this.
 */
public class ExecutionStack implements Serializable {
  private static final long serialVersionUID = -8675285470515074530L;
  private IExecutable currentStep;
  private final Deque<IExecutable> deque = new ArrayDeque<>();

  public void execute(final IDelegateBridge bridge) {
    // we were interrupted before, resume where we left off
    if (currentStep != null) {
      currentStep.execute(this, bridge);
    }
    while (!deque.isEmpty()) {
      currentStep = deque.pop();
      currentStep.execute(this, bridge);
    }
    currentStep = null;
  }

  void push(final Collection<IExecutable> executables) {
    executables.forEach(deque::push);
  }

  public void push(final IExecutable executable) {
    deque.push(executable);
  }

  public boolean isExecuting() {
    return currentStep != null;
  }

  public boolean isEmpty() {
    return deque.isEmpty();
  }

  /**
   * Describes the steps still to run, the next one first. That is the interrupted one, if there is
   * one.
   *
   * @throws IllegalStateException if one of them has no description. The steps that only old saves
   *     hold have none.
   */
  public List<StepDescription> describeRemainingSteps() {
    return Stream.concat(Stream.ofNullable(currentStep), deque.stream())
        .map(ExecutionStack::describe)
        .toList();
  }

  /**
   * Drops the steps still to run if one of them has no description, see {@link
   * #describeRemainingSteps}.
   *
   * @return whether it dropped them.
   */
  public boolean dropStepsWithoutDescription() {
    if (Stream.concat(Stream.ofNullable(currentStep), deque.stream())
        .allMatch(DescribableStep.class::isInstance)) {
      return false;
    }
    deque.clear();
    currentStep = null;
    return true;
  }

  private static StepDescription describe(final IExecutable step) {
    if (step instanceof DescribableStep describableStep) {
      return describableStep.describe();
    }
    throw new IllegalStateException("Step without a description: " + step.getClass().getName());
  }

  /**
   * Replaces everything on this stack with the remaining steps of an interrupted one, created again
   * from their descriptions.
   */
  public void resumeFrom(
      final List<StepDescription> remainingSteps,
      final Function<StepDescription, IExecutable> createStep) {
    deque.clear();
    remainingSteps.stream().map(createStep).forEach(deque::add);
    currentStep = deque.poll();
  }
}
