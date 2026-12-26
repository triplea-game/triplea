package org.triplea.generic.xml.reader;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.triplea.generic.xml.reader.annotations.BodyText;

class ExternalEntityTest {
  public static class Notes {
    @BodyText private String text;
  }

  @Test
  void entityThatNamesFileIsNotRead(@TempDir final Path folder) throws Exception {
    final Path file = Files.writeString(folder.resolve("private.txt"), "secret");

    assertThat(readNotes("<!ENTITY file SYSTEM '" + file.toUri() + "'>", "text &file;"))
        .doesNotContain("secret");
  }

  @Test
  void entityDefinedInTheXmlIsStillReplaced() throws Exception {
    assertThat(readNotes("<!ENTITY name 'value'>", "text &name;")).isEqualTo("text value");
  }

  private static String readNotes(final String entity, final String body) throws Exception {
    // the DTD file does not exist, as in many map XMLs
    final String xml =
        "<!DOCTYPE notes SYSTEM 'missing.dtd' [" + entity + "]><notes>" + body + "</notes>";
    try (XmlMapper xmlMapper =
        new XmlMapper(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)))) {
      return xmlMapper.mapXmlToObject(Notes.class).text;
    }
  }
}
