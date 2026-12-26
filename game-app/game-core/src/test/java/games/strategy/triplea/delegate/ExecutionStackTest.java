package games.strategy.triplea.delegate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import games.strategy.engine.delegate.IDelegateBridge;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class ExecutionStackTest {
  private final ExecutionStack executionStack = new ExecutionStack();

  @Test
  void testStackIsProcessedInRightOrder() {
    final List<Integer> orderCheck = new ArrayList<>();
    executionStack.push(
        List.of((stack, bridge) -> orderCheck.add(4), (stack, bridge) -> orderCheck.add(3)));
    executionStack.push(
        (stack, bridge) -> {
          // Prevent infinite loop
          if (orderCheck.contains(1)) {
            fail("Executable was executed more than once");
          }

          orderCheck.add(1);
          executionStack.push((s, b) -> orderCheck.add(2));
        });
    executionStack.push((stack, bridge) -> orderCheck.add(0));

    executionStack.execute(null);

    assertThat(orderCheck.toArray(new Integer[0])).isEqualTo(new Integer[] {0, 1, 2, 3, 4});
  }

  @Test
  void testExecuteProcessesExecutable() {
    final IExecutable mock = mock(IExecutable.class);
    final IDelegateBridge bridge = mock(IDelegateBridge.class);

    executionStack.push(mock);
    executionStack.execute(bridge);

    verify(mock).execute(executionStack, bridge);
  }

  @Test
  void testIsEmpty() {
    assertThat(executionStack.isEmpty()).isTrue();

    final IExecutable mock = mock(IExecutable.class);

    executionStack.push(mock);
    assertThat(executionStack.isEmpty()).isFalse();
    executionStack.execute(null);
    assertThat(executionStack.isEmpty()).isTrue();

    executionStack.push(List.of(mock, mock));
    assertThat(executionStack.isEmpty()).isFalse();
    executionStack.execute(null);
    assertThat(executionStack.isEmpty()).isTrue();
  }

  @Test
  void testExecutionStackIsAbortedCorrectly() {
    final IExecutable mock = mock(IExecutable.class);
    Mockito.doThrow(RuntimeException.class).doNothing().when(mock).execute(any(), any());
    executionStack.push(mock);

    assertThrows(RuntimeException.class, () -> executionStack.execute(null));

    assertDoesNotThrow(() -> executionStack.execute(null));

    verify(mock, times(2)).execute(any(), any());
  }

  @Test
  void aStackGoesOnWithTheStepsThatAnInterruptedOneDescribes() {
    final List<String> ran = new ArrayList<>();
    final ExecutionStack interrupted = new ExecutionStack();
    interrupted.push(new NamedStep("last", ran));
    interrupted.push(new NamedStep("second", ran));
    interrupted.push(
        new NamedStep("first", ran) {
          @Override
          public void execute(final ExecutionStack stack, final IDelegateBridge bridge) {
            throw new IllegalStateException("interrupted");
          }
        });
    assertThrows(IllegalStateException.class, () -> interrupted.execute(null));

    executionStack.resumeFrom(
        interrupted.describeRemainingSteps(), step -> new NamedStep(step.name(), ran));

    assertThat(executionStack.isExecuting()).isTrue();
    executionStack.execute(null);
    assertThat(ran).containsExactly("first", "second", "last");
  }

  @Test
  void aStepWithoutADescriptionIsNotLeftOutSilently() {
    executionStack.push(new NamedStep("last", List.of()));
    executionStack.push((stack, bridge) -> {});

    assertThatThrownBy(executionStack::describeRemainingSteps)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("without a description");
  }

  @AllArgsConstructor
  private static class NamedStep implements DescribableStep {
    private final String name;
    private final List<String> ran;

    @Override
    public StepDescription describe() {
      return new StepDescription(name, List.of(), List.of());
    }

    @Override
    public void execute(final ExecutionStack stack, final IDelegateBridge bridge) {
      ran.add(name);
    }
  }
}
