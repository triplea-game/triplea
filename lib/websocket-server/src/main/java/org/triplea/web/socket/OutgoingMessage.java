package org.triplea.web.socket;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** A text to send. Connections can share one, which then takes up memory only once. */
public final class OutgoingMessage {
  /** The least that a message takes up, for the objects around the text. */
  private static final int OVERHEAD_BYTES = 200;

  private final byte[] utf8;

  /** How many connections have yet to send it. Belongs to {@link MemoryBudget}. */
  int holders = 0;

  public OutgoingMessage(final String text) {
    utf8 = text.getBytes(StandardCharsets.UTF_8);
  }

  /** Returns how much memory this takes. */
  public long size() {
    return utf8.length + OVERHEAD_BYTES;
  }

  int length() {
    return utf8.length;
  }

  /**
   * Returns the end of a part of at most the given length, without splitting a character: each part
   * is checked on its own to be UTF-8.
   */
  int endOfPart(final int start, final int maxLength) {
    int end = Math.min(utf8.length, start + maxLength);
    while (end < utf8.length && (utf8[end] & 0xC0) == 0x80) {
      end--;
    }
    return end;
  }

  ByteBuffer part(final int start, final int end) {
    return ByteBuffer.wrap(utf8, start, end - start).slice();
  }

  @Override
  public String toString() {
    return new String(utf8, StandardCharsets.UTF_8);
  }
}
