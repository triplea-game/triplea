package games.strategy.engine.framework.save.game;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.framework.I18n;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.triplea.java.function.ThrowingRunnable;
import org.triplea.util.ExitStatus;

/**
 * Writes saves one after the other, on a thread of its own. So two saves of the same file can't get
 * in each other's way, and the newer one stays.
 */
@Slf4j
class SaveQueue {
  /** Much longer than any save takes, unless something is wrong, eg: the disk hangs. */
  private static final Duration MAX_WAIT_AT_EXIT = Duration.ofSeconds(20);

  enum Kind {
    AUTOSAVE,
    /** Goes before all autosaves, because the caller waits for it, eg: a save by hand. */
    AWAITED
  }

  /**
   * Saves with a higher number are newer.
   *
   * @param problem See {@link #add}.
   */
  private record Save(
      Path file,
      Kind kind,
      long number,
      ThrowingRunnable<IOException> write,
      CompletableFuture<Throwable> problem) {}

  private final ExecutorService writer =
      Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("save-writer").factory());

  /** The saves that wait for their turn, by file. The first file has waited longest. */
  private final Map<Path, Save> waitingSaves = new LinkedHashMap<>();

  @Nullable private Save saveBeingWritten;
  private long saveCount;
  private boolean exiting;

  private final Object exitLock = new Object();
  private boolean finishedForExit;

  /** Tells the player about lost saves at exit. Has to return, or the program doesn't end. */
  @Setter private volatile Consumer<String> lostSavesHandler = log::error;

  /** Returns a queue that the program finishes before it exits, whatever makes it exit. */
  static SaveQueue finishedBeforeExit() {
    final SaveQueue queue = new SaveQueue();
    // In a shutdown hook, it can be too late to show a window to the player.
    ExitStatus.addExitAction(queue::finishBeforeExit);
    try {
      Runtime.getRuntime().addShutdownHook(new Thread(queue::finishBeforeExit, "finish-saves"));
    } catch (final IllegalStateException e) {
      log.debug("The program exits already, so whoever saves now has to wait for that", e);
    }
    return queue;
  }

  /**
   * Adds a save that writes {@code file}. It replaces an older one of the same file that still
   * waits for its turn, so the queue can't grow without limit, even if the game saves faster than
   * the disk writes.
   *
   * @return Is done once {@code file} is written, whether by this save or by one that replaces it.
   *     Has the exception if that fails, and otherwise null.
   */
  synchronized CompletableFuture<Throwable> add(
      final Path file, final Kind kind, final ThrowingRunnable<IOException> write) {
    if (exiting && kind == Kind.AUTOSAVE) {
      // The game goes on for a moment after the player has left it.
      return CompletableFuture.completedFuture(null);
    }
    final @Nullable Save replaced = waitingSaves.get(file);
    final Save save =
        replaced == null
            ? new Save(file, kind, saveCount++, write, new CompletableFuture<>())
            : new Save(
                file,
                replaced.kind == Kind.AWAITED ? Kind.AWAITED : kind,
                saveCount++,
                write,
                replaced.problem);
    waitingSaves.put(file, save);
    if (replaced == null) {
      writer.execute(this::writeNext);
    }
    return save.problem;
  }

  private void writeNext() {
    final Save save = takeNext();
    final @Nullable Throwable problem = write(save);
    synchronized (this) {
      saveBeingWritten = null;
    }
    save.problem.complete(problem);
  }

  private @Nullable Throwable write(final Save save) {
    try {
      save.write.run();
      return null;
    } catch (final IOException | RuntimeException | Error e) {
      final String message = "Failed to save game to file: " + save.file.toAbsolutePath();
      if (isReportedElsewhere(save)) {
        log.info(message, e);
      } else {
        log.error(message, e);
      }
      return e;
    }
  }

  /** Whoever waits for a save reports its problem, and {@link #finishBeforeExit} those at exit. */
  private synchronized boolean isReportedElsewhere(final Save save) {
    return exiting || save.kind == Kind.AWAITED;
  }

  private synchronized Save takeNext() {
    final Collection<Save> saves = waitingSaves.values();
    final Save next =
        saves.stream()
            .filter(save -> save.kind == Kind.AWAITED)
            .findFirst()
            // There may be no time for all of them at exit, and the newest is worth most.
            .or(
                () ->
                    exiting
                        ? saves.stream().max(Comparator.comparingLong(Save::number))
                        : saves.stream().findFirst())
            .orElseThrow();
    waitingSaves.remove(next.file);
    saveBeingWritten = next;
    return next;
  }

  /**
   * Runs twice if the program exits by itself: at first while its windows still work, and again in
   * the shutdown hook, which waits for the first one to end.
   */
  @VisibleForTesting
  void finishBeforeExit() {
    synchronized (exitLock) {
      if (finishedForExit) {
        return;
      }
      finishedForExit = true;
      final Map<Path, String> problems = finish(MAX_WAIT_AT_EXIT);
      if (problems.isEmpty()) {
        return;
      }
      try {
        lostSavesHandler.accept(describe(problems));
      } catch (final RuntimeException e) {
        // must not keep the program from exiting
        log.error("Failed to tell the player about lost saves: " + problems, e);
      }
    }
  }

  private static String describe(final Map<Path, String> problems) {
    return problems.entrySet().stream()
        .map(problem -> problem.getKey().toAbsolutePath() + "\n" + problem.getValue())
        .collect(Collectors.joining("\n\n", I18n.text("game.SaveQueue.notWritten") + "\n\n", ""));
  }

  /**
   * Waits for the saves that were added so far, the newest first. Autosaves that are added from now
   * on are left out. Returns why files were not written.
   */
  Map<Path, String> finish(final Duration maxWait) {
    // without a save that is added meanwhile, eg: by a bot that saves its game when it exits
    final List<Save> saves = new ArrayList<>();
    synchronized (this) {
      exiting = true;
      if (saveBeingWritten != null) {
        saves.add(saveBeingWritten);
      }
      saves.addAll(waitingSaves.values());
    }
    CompletableFuture.allOf(saves.stream().map(Save::problem).toArray(CompletableFuture[]::new))
        .completeOnTimeout(null, maxWait.toMillis(), TimeUnit.MILLISECONDS)
        .join();
    final Map<Path, String> problems = new TreeMap<>();
    for (final Save save : saves) {
      if (!save.problem.isDone()) {
        problems.put(save.file, I18n.text("game.SaveQueue.takesLonger", maxWait.toSeconds()));
      } else if (save.problem.join() != null) {
        problems.put(save.file, save.problem.join().toString());
      } else {
        // a newer save can succeed where the older one of the same file failed
        problems.remove(save.file);
      }
    }
    return problems;
  }
}
