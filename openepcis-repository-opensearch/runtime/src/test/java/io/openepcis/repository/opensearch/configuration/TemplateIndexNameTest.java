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
package io.openepcis.repository.opensearch.configuration;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.openepcis.repository.util.EventIndexPeriod;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/**
 * The index created next to each template at start: the event index follows the configured period,
 * so a yearly layout never gets an open monthly event index (which the layout check refuses).
 */
class TemplateIndexNameTest {

  private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 12, 25, 21, 56, 47, 0, ZoneOffset.UTC);

  @Test
  void eventIndexIsYearlyWithYearPeriod() {
    assertEquals("epcis-event-2026",
        OpenSearchInitializer.templateIndexName("epcis-event", "epcis-event", EventIndexPeriod.YEAR, NOW));
  }

  @Test
  void eventIndexIsMonthlyWithMonthPeriod() {
    assertEquals("epcis-event-2026-12",
        OpenSearchInitializer.templateIndexName("epcis-event", "epcis-event", EventIndexPeriod.MONTH, NOW));
  }

  @Test
  void eventIndexFollowsAConfiguredPrefix() {
    assertEquals("events-2026",
        OpenSearchInitializer.templateIndexName("events", "events", EventIndexPeriod.YEAR, NOW));
  }

  @Test
  void otherIndicesStayMonthlyWithYearPeriod() {
    for (String index : new String[] {"capture-job", "epc", "epcis-query", "epcis-subscription", "epcis-percolator-queries"}) {
      assertEquals(index + "-2026-12",
          OpenSearchInitializer.templateIndexName(index, "epcis-event", EventIndexPeriod.YEAR, NOW));
    }
  }

  @Test
  void withoutPeriodEverythingStaysMonthly() {
    assertEquals("epcis-event-2026-12",
        OpenSearchInitializer.templateIndexName("epcis-event", "epcis-event", null, NOW));
  }
}
