package games.strategy.engine.framework.save.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import games.strategy.engine.framework.LogRecorder;
import games.strategy.engine.framework.save.game.SaveQueue.Kind;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.triplea.java.Interruptibles;
import org.triplea.util.ExitStatus;

class SaveQueueTest {
  private static final Duration LONG = Duration.ofSeconds(10);
  private static final Path FILE = Path.of("autosave.tsvg");
  private static final Path OTHER_FILE = Path.of("other.tsvg");

  private final SaveQueue queue = new SaveQueue();
  private final List<String> written = new CopyOnWriteArrayList<>();
  private final CountDownLatch diskWorks = new CountDownLatch(1);
  private final CountDownLatch savesAdded = new CountDownLatch(1);

  @AfterEach
  void repairDisk() {
    diskWorks.countDown();
  }

  /** Returns once the disk is being written to. */
  private void addSaveThatWaitsForTheDisk() {
    final CountDownLatch started = new CountDownLatch(1);
    queue.add(
        FILE,
        Kind.AUTOSAVE,
        () -> {
          started.countDown();
          Interruptibles.await(diskWorks);
          written.add("slow save");
        });
    Interruptibles.await(started);
  }

  /** The thread can also wait while it adds saves, so that has to be over first. */
  private void awaitExitOf(final Thread exiting) {
    Interruptibles.await(savesAdded);
    while (exiting.getState() != Thread.State.WAITING) {
      Thread.onSpinWait();
    }
  }

  private void addSaveThatLastsUntilTheProgramExits() {
    final Thread exiting = Thread.currentThread();
    queue.add(FILE, Kind.AUTOSAVE, () -> awaitExitOf(exiting));
  }

  @Test
  void newerSaveOfTheSameFileIsWrittenAfterTheOlderOne() {
    addSaveThatWaitsForTheDisk();
    queue.add(FILE, Kind.AUTOSAVE, () -> written.add("newer save"));

    diskWorks.countDown();

    assertThat(queue.finish(LONG)).isEmpty();
    assertThat(written).containsExactly("slow save", "newer save");
  }

  @Test
  void onlyTheNewestSaveThatWaitsForItsTurnIsWritten() {
    addSaveThatWaitsForTheDisk();
    queue.add(OTHER_FILE, Kind.AUTOSAVE, () -> written.add("older save"));
    queue.add(OTHER_FILE, Kind.AUTOSAVE, () -> written.add("newer save"));

    diskWorks.countDown();

    assertThat(queue.finish(LONG)).isEmpty();
    assertThat(written).containsExactly("slow save", "newer save");
  }

  @Test
  void saveThatSomeoneWaitsForGoesBeforeAllAutosaves() {
    addSaveThatWaitsForTheDisk();
    queue.add(OTHER_FILE, Kind.AUTOSAVE, () -> written.add("autosave"));
    queue.add(Path.of("by hand.tsvg"), Kind.AWAITED, () -> written.add("save by hand"));

    diskWorks.countDown();

    assertThat(queue.finish(LONG)).isEmpty();
    assertThat(written).containsExactly("slow save", "save by hand", "autosave");
  }

  @Test
  void autosavesAreWrittenInTurnDuringTheGame() {
    addSaveThatWaitsForTheDisk();
    queue.add(OTHER_FILE, Kind.AUTOSAVE, () -> written.add("replaced save"));
    final CompletableFuture<?> last =
        queue.add(Path.of("last.tsvg"), Kind.AUTOSAVE, () -> written.add("last save"));
    queue.add(OTHER_FILE, Kind.AUTOSAVE, () -> written.add("save that replaced it"));

    diskWorks.countDown();

    assertThat(last).succeedsWithin(LONG);
    assertThat(written).containsExactly("slow save", "save that replaced it", "last save");
  }

  @Test
  void newestAutosaveGoesFirstAtExit() {
    addSaveThatWaitsForTheDisk();
    queue.add(Path.of("1.tsvg"), Kind.AUTOSAVE, () -> written.add("oldest autosave"));
    queue.add(Path.of("2.tsvg"), Kind.AUTOSAVE, () -> written.add("autosave"));
    queue.add(Path.of("3.tsvg"), Kind.AUTOSAVE, () -> written.add("newest autosave"));
    assertThat(queue.finish(Duration.ofMillis(1))).hasSize(4);

    diskWorks.countDown();

    assertThat(queue.finish(LONG)).isEmpty();
    assertThat(written)
        .containsExactly("slow save", "newest autosave", "autosave", "oldest autosave");
  }

  @Test
  void autosaveOfTheGameThatGoesOnDuringTheExitIsLeftOut() {
    queue.finish(LONG);

    final CompletableFuture<?> autosave =
        queue.add(FILE, Kind.AUTOSAVE, () -> written.add("autosave"));

    assertThat(autosave).isCompleted();
    assertThat(queue.finish(LONG)).isEmpty();
    assertThat(written).isEmpty();
  }

  @Test
  void replacedSaveIsNotReportedAsFailed() {
    try (LogRecorder log = new LogRecorder(SaveQueue.class)) {
      addSaveThatWaitsForTheDisk();
      queue.add(OTHER_FILE, Kind.AUTOSAVE, () -> written.add("older save"));
      queue.add(OTHER_FILE, Kind.AUTOSAVE, () -> written.add("newer save"));

      diskWorks.countDown();

      assertThat(queue.finish(LONG)).isEmpty();
      assertThat(log.getMessages()).isEmpty();
    }
  }

  @Test
  void saveOnHangingDiskIsGivenUp() {
    addSaveThatWaitsForTheDisk();

    assertThat(queue.finish(Duration.ofMillis(50))).containsOnlyKeys(FILE);
  }

  @Test
  void playerIsToldOnceAtExitWhichSavesAreLostAndWhy() {
    final List<String> told = new ArrayList<>();
    queue.setLostSavesHandler(told::add);
    addSaveThatLastsUntilTheProgramExits();
    queue.add(
        OTHER_FILE,
        Kind.AUTOSAVE,
        () -> {
          throw new IOException("No space left on device");
        });
    queue.add(
        Path.of("by hand.tsvg"),
        Kind.AWAITED,
        () -> {
          throw new IOException("Read-only file system");
        });

    savesAdded.countDown();
    queue.finishBeforeExit();
    queue.finishBeforeExit();

    assertThat(told)
        .singleElement(InstanceOfAssertFactories.STRING)
        .contains(OTHER_FILE.toAbsolutePath() + "\njava.io.IOException: No space left on device")
        .contains("java.io.IOException: Read-only file system")
        .doesNotContain(FILE.toString());
  }

  @Test
  void programExitsEvenIfThePlayerCannotBeTold() {
    queue.setLostSavesHandler(
        message -> {
          throw new IllegalStateException("expected by the test");
        });
    addSaveThatLastsUntilTheProgramExits();
    queue.add(
        OTHER_FILE,
        Kind.AUTOSAVE,
        () -> {
          throw new IOException("No space left on device");
        });

    savesAdded.countDown();
    assertThatCode(queue::finishBeforeExit).doesNotThrowAnyException();
  }

  @Test
  void callerLearnsWhyTheSaveFailed() {
    final CompletableFuture<Throwable> save =
        queue.add(
            FILE,
            Kind.AWAITED,
            () -> {
              throw new IOException("No space left on device");
            });

    assertThat(save)
        .succeedsWithin(LONG, InstanceOfAssertFactories.THROWABLE)
        .hasMessage("No space left on device");
  }

  /**
   * Exits a real program while it writes a save. A thread doesn't keep this one from ending, so the
   * save is lost if nothing waits for it.
   */
  @ParameterizedTest
  @EnumSource
  void saveIsFinishedWhateverEndsTheProgram(final ProgramEnd programEnd, @TempDir final Path folder)
      throws Exception {
    final Path save = folder.resolve("save.tsvg");
    final Path output = folder.resolve("output.txt");

    final Process program =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp",
                System.getProperty("java.class.path"),
                ProgramThatSaves.class.getName(),
                programEnd.name(),
                save.toString())
            .redirectErrorStream(true)
            .redirectOutput(output.toFile())
            .start();

    assertThat(program.waitFor(60, TimeUnit.SECONDS)).isTrue();
    assertThat(save).as(Files.readString(output)).hasContent("saved");
  }

  enum ProgramEnd {
    EXIT_STATUS,
    SYSTEM_EXIT,
    LAST_THREAD_ENDS
  }

  static class ProgramThatSaves {
    public static void main(final String[] args) {
      final CountDownLatch started = new CountDownLatch(1);
      SaveQueue.finishedBeforeExit()
          .add(
              Path.of(args[1]),
              Kind.AUTOSAVE,
              () -> {
                started.countDown();
                Interruptibles.sleep(500);
                Files.writeString(Path.of(args[1]), "saved");
              });
      Interruptibles.await(started);
      switch (ProgramEnd.valueOf(args[0])) {
        case EXIT_STATUS -> ExitStatus.SUCCESS.exit();
        case SYSTEM_EXIT -> System.exit(0);
        case LAST_THREAD_ENDS -> {}
      }
    }
  }

  @Test
  void saveThatIsAddedDuringTheWaitIsNotGivenUp() {
    final Thread waiting = Thread.currentThread();
    queue.add(
        FILE,
        Kind.AUTOSAVE,
        () -> {
          awaitExitOf(waiting);
          queue.add(OTHER_FILE, Kind.AWAITED, () -> Interruptibles.await(diskWorks));
        });

    savesAdded.countDown();
    assertThat(queue.finish(LONG)).isEmpty();
  }

  @Test
  void savesGoOnAfterOneFailed() {
    final Thread waiting = Thread.currentThread();
    queue.add(
        FILE,
        Kind.AUTOSAVE,
        () -> {
          awaitExitOf(waiting);
          throw new IllegalStateException("expected by the test");
        });
    queue.add(OTHER_FILE, Kind.AUTOSAVE, () -> written.add("next save"));

    savesAdded.countDown();
    assertThat(queue.finish(LONG)).containsOnlyKeys(FILE);
    assertThat(written).containsExactly("next save");
  }
}
