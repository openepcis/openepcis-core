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
package io.openepcis.repository.exception;

import io.openepcis.model.epcis.exception.EPCISException;
import java.time.Duration;

/**
 * The event store is overloaded for the moment: it refused the request because its queues or its
 * pool of points in time were full, not because of anything in the request. Answered as 503 with
 * {@code Retry-After} (RFC 9110, 15.6.4), since the same request is expected to succeed later.
 * The message is for the client and names nothing internal; the store's own answer is the cause.
 */
public class StoreBusyException extends EPCISException {

  private final Duration retryAfter;

  public StoreBusyException(final Duration retryAfter, final Throwable cause) {
    super("The event store is busy. Please retry in " + seconds(retryAfter) + " seconds.", 503, cause);
    this.retryAfter = retryAfter;
  }

  /** Whole seconds, rounded up and at least one: the only form of delay Retry-After allows. */
  public static long seconds(final Duration retryAfter) {
    return Math.max(1, (retryAfter.toMillis() + 999) / 1000);
  }

  /** How long a client should wait before it asks again. */
  public Duration getRetryAfter() {
    return retryAfter;
  }
}
