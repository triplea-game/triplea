package games.strategy.triplea.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

final class SelectionComponentUiUtilsTest {
  @Nested
  final class ToStringOfOptionalPathTest {
    @Test
    void shouldReturnAbsolutePathWhenPresent() {
      final Path path = Path.of(".");

      assertThat(SelectionComponentUiUtils.toString(Optional.of(path)))
          .isEqualTo(path.toAbsolutePath().toString());
    }

    @Test
    void shouldReturnEmptyStringWhenAbsent() {
      assertThat(SelectionComponentUiUtils.toString(Optional.empty())).isEmpty();
    }
  }

  @Nested
  final class ParseAbsoluteUriTest {
    @Test
    void shouldAcceptAFullAddressWithSpacesAround() {
      assertThat(SelectionComponentUiUtils.parseAbsoluteUri(" https://dice.example.com/roll "))
          .contains(URI.create("https://dice.example.com/roll"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "dice.example.com", "https://not valid"})
    void shouldBeEmptyWhenNotAFullAddress(final String text) {
      assertThat(SelectionComponentUiUtils.parseAbsoluteUri(text)).isEmpty();
    }
  }

  @Nested
  final class ToSignInProblemTest {
    @Test
    void shouldKeepTheFirstLineWithoutTheUsername() {
      final var failure =
          new IllegalStateException(
              "Couldn't find an account with the username Veqryn in the selected forum.\n1) ...");

      assertThat(SelectionComponentUiUtils.toSignInProblem(failure, "Veqryn"))
          .isEqualTo(
              "Couldn't find an account with the username you entered in the selected forum.");
    }

    @Test
    void shouldSayUnknownWhenThereIsNoMessage() {
      assertThat(SelectionComponentUiUtils.toSignInProblem(new IllegalStateException(), "Veqryn"))
          .isEqualTo("unknown error");
    }
  }
}
