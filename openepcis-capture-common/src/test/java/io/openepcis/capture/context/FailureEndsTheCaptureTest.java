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
package io.openepcis.capture.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import io.openepcis.capture.context.delegates.ExceptionDelegate;
import io.openepcis.model.dto.CaptureJobStatusMessage;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A document that cannot be parsed ends its event stream with a failure, and the stream never
 * completes. The job was saved with its error but without finishedAt, so it reported "running"
 * forever and a client polling it never got an answer.
 */
class FailureEndsTheCaptureTest {

  @Test
  @DisplayName("a failed capture is saved as finished, not running")
  void failureFinishesTheJob() {
    final AtomicReference<CaptureJobStatusMessage> saved = new AtomicReference<>();
    final ExceptionDelegate delegate = new ExceptionDelegate(null) {
      @Override
      public void accept(CaptureContext context) {
        saved.set(context.toCaptureJobStatusMessage());
      }
    };
    final DefaultCaptureContext context = new DefaultCaptureContext("application/ld+json", null, null,
        null, "rollback", Optional.empty(), new AtomicReference<>(), delegate, "test", null, null);

    context.fail(new IllegalStateException("Unexpected character at line 1"));

    assertNotNull(context.getFinishedAt().get());
    assertNotNull(saved.get());
    assertFalse(saved.get().isRunning());
    assertFalse(saved.get().isSuccess());
  }

  @Test
  @DisplayName("a second failure keeps the time the capture ended")
  void secondFailureKeepsTheEnd() {
    final DefaultCaptureContext context = new DefaultCaptureContext("application/ld+json", null, null,
        null, "rollback", Optional.empty(), new AtomicReference<>(), new ExceptionDelegate(null) {
          @Override
          public void accept(CaptureContext c) {}
        }, "test", null, null);
    context.fail(new IllegalStateException("first"));
    final OffsetDateTime ended = context.getFinishedAt().get();
    context.fail(new IllegalStateException("second"));
    assertEquals(ended, context.getFinishedAt().get());
    assertEquals(2, context.getThrowableRef().get().size());
  }
}
