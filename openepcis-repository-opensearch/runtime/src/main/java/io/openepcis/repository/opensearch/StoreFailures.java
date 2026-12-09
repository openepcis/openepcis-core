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
package io.openepcis.repository.opensearch;

import io.openepcis.model.epcis.exception.EPCISException;
import io.openepcis.repository.exception.StoreBusyException;
import java.time.Duration;
import org.opensearch.client.opensearch._types.OpenSearchException;
import org.opensearch.client.transport.httpclient5.ResponseException;

/**
 * What a failed OpenSearch call means for the client of the repository, decided in one place.
 *
 * <ul>
 *   <li><b>Busy</b>: the store refused for load, with 429 or 503 or a
 *       {@code rejected_execution_exception} (full search queue, full pool of points in time).
 *       Nothing is wrong with the request, so it becomes a {@link StoreBusyException}: 503 with
 *       {@code Retry-After}.
 *   <li><b>Refused</b>: any other answer of the store, such as 403 from document-level security,
 *       keeps the store's status as an {@link EPCISException}. Its message names the status only:
 *       the store's own message carries host names, URIs and index names, which stay in the cause
 *       and the log.
 *   <li>Anything else is not an answer of the store and passes through unchanged.
 * </ul>
 *
 * The client delivers a store's answer as a bare {@link ResponseException}, wrapped in a transport
 * exception, or as an {@link OpenSearchException}; the cause chain is searched for all of them.
 */
public final class StoreFailures {

  private StoreFailures() {}

  /** The HTTP status of the store's answer this failure is or carries, or -1 if it carries none. */
  public static int status(final Throwable failure) {
    for (Throwable t = failure; t != null; t = t.getCause() == t ? null : t.getCause()) {
      if (t instanceof ResponseException response) {
        return response.status();
      }
      if (t instanceof OpenSearchException answer) {
        return answer.status();
      }
    }
    return -1;
  }

  /** Whether the store refused for load rather than for anything in the request. */
  public static boolean busy(final Throwable failure) {
    final int status = status(failure);
    return status == 429 || status == 503 || PitPaginationProvider.isPitPoolExhausted(failure);
  }

  /** The failure as the repository reports it (see the class comment). */
  public static Throwable translate(final Throwable failure, final Duration retryAfter) {
    if (failure instanceof EPCISException) {
      return failure;
    }
    if (busy(failure)) {
      return new StoreBusyException(retryAfter, failure);
    }
    final int status = status(failure);
    if (status > 0) {
      return new EPCISException("The event store refused the request (HTTP " + status + ").", status, failure);
    }
    return failure;
  }
}
