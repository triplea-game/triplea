package games.strategy.engine.framework;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Unit;
import games.strategy.engine.history.Event;
import games.strategy.engine.history.HistoryNode;
import games.strategy.engine.history.HistoryWriter;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.triplea.io.IoUtils;

final class GameDataManagerTest {
  @Nested
  final class RoundTripTest {
    @Test
    void shouldPreserveGameName() throws Exception {
      final GameData data = new GameData();
      final byte[] bytes = IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, data));
      final GameData loaded =
          IoUtils.readFromMemory(bytes, GameDataManager::loadGame).orElseThrow();
      assertEquals(loaded.getGameName(), data.getGameName());
    }

    /**
     * Saving from the history panel deep-copies the history, so units in the rendering data of the
     * history nodes still reference the GameData they were copied from. That GameData is then
     * serialized as a nested object, and on load its TechTracker (issue #15285) and its listeners,
     * which changes in the history notify, must be restored too.
     */
    @Test
    void shouldRestoreTransientFieldsOfGameDataReferencedByHistoryRenderingData() throws Exception {
      final GameData data = TestMapGameData.REVISED.getGameData();
      final HistoryWriter historyWriter = data.getHistory().getHistoryWriter();
      historyWriter.startNextStep("step", "delegate", null, "Step");
      historyWriter.startEvent("event");
      historyWriter.setRenderingData(new ArrayList<>(data.getUnits().getUnits()));
      final GameData deepCopy;
      try (GameData.Unlocker ignored = data.acquireWriteLock()) {
        deepCopy =
            GameDataUtils.cloneGameData(
                    data,
                    GameDataManager.Options.builder()
                        .withHistoryCopyMode(GameDataManager.Options.HistoryCopyMode.DEEP)
                        .withDelegates(true)
                        .build())
                .orElseThrow();
      }

      final byte[] bytes = IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, deepCopy));
      final GameData loaded =
          IoUtils.readFromMemory(bytes, GameDataManager::loadGame).orElseThrow();

      final List<Unit> renderedUnits = getRenderedUnits(loaded);
      assertThat(renderedUnits).isNotEmpty();
      for (final Unit unit : renderedUnits) {
        assertThat(unit.getData().getTechTracker()).isNotNull();
        assertThat(unit.getUnitAttachment().getMovement(unit.getOwner())).isNotNegative();
        assertThatCode(() -> unit.getData().getMap().getTerritories().get(0).notifyChanged())
            .doesNotThrowAnyException();
      }
    }

    private List<Unit> getRenderedUnits(final GameData data) {
      final List<Unit> units = new ArrayList<>();
      final var nodes = ((HistoryNode) data.getHistory().getRoot()).preorderEnumeration();
      while (nodes.hasMoreElements()) {
        if (nodes.nextElement() instanceof Event event
            && event.getRenderingData() instanceof Collection<?> renderingData) {
          renderingData.stream()
              .filter(Unit.class::isInstance)
              .map(Unit.class::cast)
              .forEach(units::add);
        }
      }
      return units;
    }
  }

  @Nested
  final class LoadGameTest {
    private final Logger logger = (Logger) LoggerFactory.getLogger(GameDataManager.class);
    private final ListAppender<ILoggingEvent> logged = new ListAppender<>();

    @BeforeEach
    void captureLog() {
      logger.setLevel(Level.WARN);
      logged.start();
      logger.addAppender(logged);
    }

    @AfterEach
    void stopCapturingLog() {
      logger.detachAppender(logged);
      logger.setLevel(null);
    }

    @Test
    void fileThatIsNotGzipIsAWarningRatherThanAReportableError() {
      final byte[] notGzip = "not a save game".getBytes(StandardCharsets.UTF_8);

      assertThat(GameDataManager.loadGame(new ByteArrayInputStream(notGzip))).isEmpty();
      assertThat(logged.list).extracting(ILoggingEvent::getLevel).containsExactly(Level.WARN);
    }
  }

  @Nested
  final class SaveGameTest {
    @Test
    void shouldCloseOutputStream() throws Exception {
      final OutputStream os = mock(OutputStream.class);

      GameDataManager.saveGame(os, new GameData());

      verify(os).close();
    }
  }

  @Nested
  final class UnreadableSaveTest {
    private final List<String> updateNeeded = new ArrayList<>();

    @BeforeEach
    void collectExplanations() {
      UpdateNeededHandler.setHandler(updateNeeded::add);
    }

    @AfterEach
    void stopCollecting() {
      UpdateNeededHandler.setHandler(explanation -> {});
    }

    @Test
    void asksForAnUpdateWhenANewerVersionSavedIt() throws Exception {
      final byte[] save = saveWithoutGame("2027-01.17.17000");

      assertThat(load(save, "2026-12.16.16040")).isEmpty();

      assertThat(updateNeeded).singleElement().asString().contains("2027-01.17.17000");
    }

    @ParameterizedTest
    @CsvSource({
      "2026.06.16.15630, 2026-12.16.16040",
      "2026-12.16.16040, 2026-12.16.16040",
      "2026-12.16.16040, 0.0+00000",
      "0.0+00000,        2026-12.16.16040",
    })
    void doesNotAskForAnUpdateWhenNoNewerVersionSavedIt(
        final String savedBy, final String ourVersion) throws Exception {
      assertThat(load(saveWithoutGame(savedBy), ourVersion)).isEmpty();

      assertThat(updateNeeded).isEmpty();
    }

    /** Version 2.5 had a higher build number than those that came after it. */
    @Test
    @SuppressWarnings("deprecation")
    void doesNotAskForAnUpdateWhenAVersionFromBefore2026SavedIt() throws Exception {
      final byte[] save = saveWithoutGame(new games.strategy.util.Version("2.5.22294"));

      assertThat(load(save, "2026-12.16.16040")).isEmpty();

      assertThat(updateNeeded).isEmpty();
    }

    @Test
    void doesNotAskForAnUpdateWhenTheSaveIsCutOff() throws Exception {
      final byte[] save = saveWithoutGame("2027-01.17.17000");
      final byte[] cutOff = Arrays.copyOf(save, save.length - 10);

      assertThatThrownBy(() -> load(cutOff, "2026-12.16.16040")).isInstanceOf(EOFException.class);

      assertThat(updateNeeded).isEmpty();
    }

    private Optional<GameData> load(final byte[] save, final String ourVersion) throws IOException {
      return GameDataManager.loadGameUncompressed(new ByteArrayInputStream(save), ourVersion);
    }

    private byte[] saveWithoutGame(final Object savedBy) throws IOException {
      return IoUtils.writeToMemory(
          os -> {
            final ObjectOutputStream out = new ObjectOutputStream(os);
            out.writeObject(savedBy);
            out.writeObject("something that only the other version understands");
            out.flush();
          });
    }
  }
}
