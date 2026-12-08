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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

import io.openepcis.model.epcis.exception.EPCISException;
import io.openepcis.repository.exception.StoreBusyException;
import java.time.Duration;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;
import org.opensearch.client.opensearch._types.ErrorResponse;
import org.opensearch.client.opensearch._types.OpenSearchException;

class StoreFailuresTest {

  private static final Duration RETRY = Duration.ofSeconds(7);

  private static OpenSearchException answer(final int status, final String type, final String reason) {
    return new OpenSearchException(ErrorResponse.of(r -> r.status(status).error(e -> e.type(type).reason(reason))));
  }

  @Test
  void aStoreRefusingForLoadIsBusyWithRetryAfterAndNamesNothingInternal() {
    for (Throwable refused : new Throwable[] {
        answer(429, "rejected_execution_exception", "Trying to create too many Point In Time contexts on host opensearch-epc-is:9200"),
        answer(503, "unavailable_shards_exception", "primary shard is not active"),
        new CompletionException(answer(429, "es_rejected_execution_exception", "rejected execution of search on [epcis-event-2025-03]"))}) {
      final Throwable translated = StoreFailures.translate(refused, RETRY);
      final StoreBusyException busy = assertInstanceOf(StoreBusyException.class, translated, refused.toString());
      assertEquals(503, busy.getStatus());
      assertEquals(RETRY, busy.getRetryAfter());
      assertFalse(busy.getMessage().contains("opensearch") || busy.getMessage().contains("epcis-event"), busy.getMessage());
      assertSame(refused, busy.getCause(), "the store's answer stays as the cause, for the log");
    }
  }

  @Test
  void anyOtherAnswerOfTheStoreKeepsItsStatusButNotItsMessage() {
    final Throwable translated = StoreFailures.translate(answer(403, "security_exception", "no permissions for [indices:data/read/search] on epcis-event-2025-03"), RETRY);
    final EPCISException refused = assertInstanceOf(EPCISException.class, translated);
    assertFalse(translated instanceof StoreBusyException);
    assertEquals(403, refused.getStatus());
    assertEquals("The event store refused the request (HTTP 403).", refused.getMessage());
  }

  @Test
  void whatIsNoAnswerOfTheStorePassesThrough() {
    final IllegalStateException other = new IllegalStateException("not the store");
    assertSame(other, StoreFailures.translate(other, RETRY));
    final EPCISException already = new EPCISException("already decided", 404);
    assertSame(already, StoreFailures.translate(already, RETRY));
  }
}
