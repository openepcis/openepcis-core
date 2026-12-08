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
package io.openepcis.repository.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.OffsetDateTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class EventIndexPeriodTest {

  @Test
  void anEventIsFiledUnderItsUtcPeriod() {
    // 23:30 at -02:00 on New Year's Eve is already the next year in UTC
    final OffsetDateTime lateNewYearsEve = OffsetDateTime.parse("2025-12-31T23:30:00-02:00");
    assertEquals("epcis-event-2026", EventIndexPeriod.YEAR.indexName("epcis-event", lateNewYearsEve));
    assertEquals("epcis-event-2026-01", EventIndexPeriod.MONTH.indexName("epcis-event", lateNewYearsEve));
    final OffsetDateTime march = OffsetDateTime.parse("2025-03-05T10:00:00+01:00");
    assertEquals("epcis-event-2025", EventIndexPeriod.YEAR.indexName("epcis-event", march));
    assertEquals("epcis-event-2025-03", EventIndexPeriod.MONTH.indexName("epcis-event", march));
  }

  @Test
  void anIndexNameTellsItsPeriod() {
    assertEquals(Optional.of(EventIndexPeriod.YEAR), EventIndexPeriod.of("epcis-event", "epcis-event-2025"));
    assertEquals(Optional.of(EventIndexPeriod.MONTH), EventIndexPeriod.of("epcis-event", "epcis-event-2025-03"));
    assertEquals(Optional.empty(), EventIndexPeriod.of("epcis-event", "epcis-event-archive"));
    assertEquals(Optional.empty(), EventIndexPeriod.of("epcis-event", "epcis-events-2025"));
    assertEquals(Optional.empty(), EventIndexPeriod.of("epcis-event", "capture-job-2025-03"));
  }
}
