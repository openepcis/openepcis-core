/*
 * Copyright 2022-2026 benelog GmbH & Co. KG
 *
 *     Licensed under the Apache License, Version 2.0 (the "License");
 *     you may not use this file except in compliance with the License.
 *     You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 *     Unless required by applicable law or agreed to in writing, software
 *     distributed under the License is distributed on an "AS IS" BASIS,
 *     WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *     See the License for the specific language governing permissions and
 *     limitations under the License.
 */
package io.openepcis.service.util;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.openepcis.model.epcis.exception.CaptureLimitExceededException;
import io.smallrye.mutiny.Multi;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SpooledBodyTest {

  @TempDir Path directory;

  @Test
  @DisplayName("a body in pieces with pauses lands byte for byte, and can be read twice")
  void piecesWithPauses() throws IOException {
    final byte[] document = new byte[300_000];
    new Random(7).nextBytes(document);
    final List<ByteBuffer> pieces = new ArrayList<>();
    for (int i = 0; i < document.length; i += 1400) {
      pieces.add(ByteBuffer.wrap(document, i, Math.min(1400, document.length - i)).slice());
    }
    // the spool asks for one piece at a time; the socket holds the rest back meanwhile
    final Multi<ByteBuffer> body = Multi.createFrom().ticks().every(Duration.ofMillis(1))
        .onOverflow().buffer(pieces.size())
        .select().first(pieces.size())
        .map(tick -> pieces.get(tick.intValue()));

    final SpooledBody spooled = SpooledBody.spool(body, directory, Long.MAX_VALUE)
        .await().atMost(Duration.ofSeconds(30));

    assertEquals(document.length, spooled.size());
    try (InputStream first = spooled.open(); InputStream second = spooled.open()) {
      spooled.discard();
      assertTrue(isEmpty(directory), "the file leaves the directory on discard");
      assertArrayEquals(document, first.readAllBytes());
      assertArrayEquals(document, second.readAllBytes(), "open streams still read it");
    }
  }

  @Test
  @DisplayName("a body above the limit fails with CaptureLimitExceededException and leaves nothing behind")
  void aboveTheLimit() {
    final Multi<ByteBuffer> body = Multi.createFrom().range(0, 100)
        .map(i -> ByteBuffer.wrap(new byte[1024]));

    final Throwable failure = assertThrows(Throwable.class,
        () -> SpooledBody.spool(body, directory, 10 * 1024).await().atMost(Duration.ofSeconds(10)));

    assertInstanceOf(CaptureLimitExceededException.class,
        failure instanceof CaptureLimitExceededException ? failure : failure.getCause());
    assertTrue(isEmpty(directory));
  }

  @Test
  @DisplayName("a body that breaks off leaves nothing behind")
  void bodyBreaksOff() {
    final Multi<ByteBuffer> body = Multi.createBy().concatenating().streams(
        Multi.createFrom().items(ByteBuffer.wrap(new byte[4096])),
        Multi.createFrom().failure(new IOException("connection reset")));

    assertThrows(Throwable.class,
        () -> SpooledBody.spool(body, directory, Long.MAX_VALUE).await().atMost(Duration.ofSeconds(10)));
    assertTrue(isEmpty(directory));
  }

  @Test
  @DisplayName("an empty body gives an empty file")
  void emptyBody() throws IOException {
    final SpooledBody spooled = SpooledBody.spool(Multi.createFrom().empty(), directory, 10)
        .await().atMost(Duration.ofSeconds(10));
    assertEquals(0, spooled.size());
    try (InputStream in = spooled.open()) {
      assertEquals(-1, in.read());
    }
    spooled.discard();
  }

  private static boolean isEmpty(Path directory) {
    try (Stream<Path> files = Files.list(directory)) {
      return files.findAny().isEmpty();
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }
}
