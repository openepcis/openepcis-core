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

import io.openepcis.repository.util.EventIndexPeriod;
import java.util.List;
import org.junit.jupiter.api.Test;

class EventIndexLayoutCheckTest {

  private static final List<String> INDICES = List.of(
      "epcis-event-2024", "epcis-event-2025", "epcis-event-2025-03", "epcis-event-2026-12", "epcis-event-archive");

  @Test
  void indicesOfTheOtherPeriodAreNamed() {
    assertEquals(List.of("epcis-event-2025-03", "epcis-event-2026-12"),
        EventIndexLayoutCheck.otherPeriod("epcis-event", EventIndexPeriod.YEAR, INDICES));
    assertEquals(List.of("epcis-event-2024", "epcis-event-2025"),
        EventIndexLayoutCheck.otherPeriod("epcis-event", EventIndexPeriod.MONTH, INDICES));
  }

  @Test
  void aStoreOfOnePeriodPasses() {
    assertEquals(List.of(), EventIndexLayoutCheck.otherPeriod("epcis-event", EventIndexPeriod.YEAR,
        List.of("epcis-event-2024", "epcis-event-2025", "epcis-event-archive")));
  }
}
