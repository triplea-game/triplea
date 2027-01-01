package games.strategy.triplea.delegate;

import games.strategy.engine.data.serializer.SaveFields;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;
import lombok.experimental.UtilityClass;

/**
 * Turns the steps that an {@link ExecutionStack} still has to run into JSON and back.
 *
 * <p>The objects through which steps pass results on to each other are in a list of their own. A
 * step refers to them by their position there, so that steps that shared one share it again.
 */
@UtilityClass
public class ExecutionStackJson {

  /**
   * Writes the steps on the stack.
   *
   * @param writeShared writes the fields of an object that steps share.
   * @throws IllegalStateException if there is a step that only old saves hold.
   */
  public static void write(
      final ExecutionStack stack,
      final BiConsumer<Object, SaveFields> writeShared,
      final SaveFields out) {
    final List<StepDescription> steps = stack.describeRemainingSteps();
    final List<Object> shared = new ArrayList<>();
    // by identity, because two fire rounds without results yet are equal
    final Map<Object, Integer> positions = new IdentityHashMap<>();
    for (final StepDescription step : steps) {
      for (final Object object : step.shared()) {
        if (positions.putIfAbsent(object, shared.size()) == null) {
          shared.add(object);
        }
      }
    }
    out.putObjects("sharedBySteps", shared, writeShared);
    out.putObjects(
        "steps",
        steps,
        (step, stepOut) -> {
          stepOut.put("name", step.name());
          stepOut.putNumbers("shared", step.shared().stream().map(positions::get).toList());
          stepOut.putNames("arguments", step.arguments());
        });
  }

  /**
   * Puts the steps back on the stack.
   *
   * @param readShared reads what {@code writeShared} wrote.
   */
  public static void read(
      final SaveFields in,
      final Function<SaveFields, Object> readShared,
      final ExecutionStack stack,
      final Function<StepDescription, IExecutable> createStep) {
    final List<Object> shared = in.objects("sharedBySteps", readShared);
    final List<StepDescription> steps =
        in.objects(
            "steps",
            stepIn ->
                new StepDescription(
                    stepIn.string("name"),
                    stepIn.numbers("shared", 0, shared.size() - 1).stream()
                        .map(shared::get)
                        .toList(),
                    stepIn.strings("arguments")));
    stack.resumeFrom(steps, createStep);
  }
}
