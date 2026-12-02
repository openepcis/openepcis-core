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

import io.openepcis.model.epcis.exception.CaptureLimitExceededException;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.AsynchronousFileChannel;
import java.nio.channels.CompletionHandler;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A request body written to a temporary file as it arrives.
 *
 * <p>Each piece is written with an {@link AsynchronousFileChannel}: no thread waits for the
 * network, and the next piece is only requested once the previous one is on disk, so a slow
 * disk slows the sender down instead of filling the heap. Whoever needs the document afterwards
 * reads it from the file, as often as it needs to, at its own pace.
 *
 * <p>{@link #open()} the streams you need, then {@link #discard()}: the file disappears from the
 * directory at once, and the open streams keep reading it until they are closed.
 */
public final class SpooledBody {

  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(SpooledBody.class);

  private final Path path;
  private final long size;

  private SpooledBody(Path path, long size) {
    this.path = path;
    this.size = size;
  }

  /**
   * Writes the body to a new file in the system's temporary directory.
   *
   * @param body the body as it arrives
   * @param limit the largest body accepted, in bytes; a larger one fails with {@link
   *     CaptureLimitExceededException} as soon as the limit is passed, and nothing is left on disk
   */
  public static Uni<SpooledBody> spool(Multi<ByteBuffer> body, long limit) {
    return spool(body, Path.of(System.getProperty("java.io.tmpdir")), limit);
  }

  static Uni<SpooledBody> spool(Multi<ByteBuffer> body, Path directory, long limit) {
    return Uni.createFrom()
        .item(() -> {
          try {
            return Files.createTempFile(directory, "epcis-body-", ".spool");
          } catch (IOException e) {
            throw new SpoolException(e);
          }
        })
        .chain(path -> {
          final AsynchronousFileChannel channel;
          try {
            channel = AsynchronousFileChannel.open(path, StandardOpenOption.WRITE);
          } catch (IOException e) {
            delete(path);
            return Uni.createFrom().failure(e);
          }
          final AtomicLong written = new AtomicLong();
          return body
              .onItem().transformToUniAndConcatenate(piece -> {
                final long position = written.getAndAdd(piece.remaining());
                if (written.get() > limit) {
                  return Uni.createFrom().<Void>failure(new CaptureLimitExceededException(
                      "document size must be within " + limit + " bytes"));
                }
                return write(channel, piece, position);
              })
              .collect().last()
              .onTermination().invoke((last, failure, cancelled) -> {
                close(channel);
                if (failure != null || cancelled) {
                  delete(path);
                }
              })
              .map(ignored -> new SpooledBody(path, written.get()));
        })
        .onFailure(SpoolException.class).transform(Throwable::getCause);
  }

  private static Uni<Void> write(AsynchronousFileChannel channel, ByteBuffer piece, long position) {
    return Uni.createFrom()
        .<Integer>emitter(emitter -> channel.write(piece, position, null,
            new CompletionHandler<Integer, Void>() {
              @Override
              public void completed(Integer count, Void attachment) {
                emitter.complete(count);
              }

              @Override
              public void failed(Throwable failure, Void attachment) {
                emitter.fail(failure);
              }
            }))
        // a write may take only part of the piece; the rest follows right behind it
        .chain(count -> piece.hasRemaining()
            ? write(channel, piece, position + count)
            : Uni.createFrom().voidItem());
  }

  /** The number of bytes the body had. */
  public long size() {
    return size;
  }

  /** A new stream over the whole body, from its first byte. */
  public InputStream open() throws IOException {
    return Files.newInputStream(path);
  }

  /**
   * Removes the file. Streams opened before keep reading it; the space is freed when the last of
   * them is closed.
   */
  public void discard() {
    delete(path);
  }

  private static void close(AsynchronousFileChannel channel) {
    try {
      channel.close();
    } catch (IOException e) {
      log.warn("could not close a spooled body: {}", e.getMessage());
    }
  }

  private static void delete(Path path) {
    try {
      Files.deleteIfExists(path);
    } catch (IOException e) {
      log.warn("could not remove spooled body {}: {}", path, e.getMessage());
    }
  }

  /** Carries an {@link IOException} out of a supplier; unwrapped before anyone sees it. */
  private static final class SpoolException extends RuntimeException {
    SpoolException(IOException cause) {
      super(cause);
    }
  }
}
