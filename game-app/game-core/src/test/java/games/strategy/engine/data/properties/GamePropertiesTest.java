package games.strategy.engine.data.properties;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

final class GamePropertiesTest {
  @Nested
  final class ReadWriteEditablePropertiesTest {
    @Test
    void shouldBeAbleToRoundTripEditableProperties() throws Exception {
      final List<StringProperty> expected =
          List.of(
              new StringProperty("name1", "description1", "value1"),
              new StringProperty("name2", "description2", "value2"),
              new StringProperty("name3", "description3", "value3"));

      final byte[] bytes = GameProperties.writeEditableProperties(expected);
      final List<IEditableProperty<?>> actual = GameProperties.readEditableProperties(bytes);

      assertThat(actual).isEqualTo(expected);
    }
  }

  @Nested
  final class ConcurrentEditablePropertiesTest {
    @Test
    @DisplayName("Read editable properties while another thread changes their ordering")
    void shouldReadEditablePropertiesWhileOrderingChanges() throws Exception {
      final GameProperties gameProperties = new GameProperties(new GameData());
      for (int i = 0; i < 1000; i++) {
        gameProperties.addEditableProperty(new StringProperty("name" + i, "description", "value"));
      }

      final CountDownLatch start = new CountDownLatch(1);
      final AtomicBoolean readerDone = new AtomicBoolean();
      final ExecutorService executor = Executors.newSingleThreadExecutor();
      try {
        final Future<?> writer =
            executor.submit(
                () -> {
                  start.await();
                  while (!readerDone.get()) {
                    gameProperties.set("changing", "value");
                    gameProperties.set("changing", null);
                  }
                  return null;
                });
        start.countDown();
        try {
          for (int i = 0; i < 1000; i++) {
            assertThat(gameProperties.getEditableProperties())
                .as("concurrent ordering changes must not corrupt the read")
                .hasSize(1000);
          }
        } finally {
          readerDone.set(true);
        }
        writer.get(10, TimeUnit.SECONDS);
      } finally {
        readerDone.set(true);
        executor.shutdownNow();
      }
    }
  }
}
