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
import java.util.List;
import org.junit.jupiter.api.Test;

class CaptureJobIndexLayoutTest {

  @Test
  void theSharedIndexIsTheUtcMonthAndNamesNoTenant() {
    // 23:30 at -02:00 on New Year's Eve is already January in UTC
    final OffsetDateTime lateNewYearsEve = OffsetDateTime.parse("2025-12-31T23:30:00-02:00");
    assertEquals("capture-job-2026-01", CaptureJobIndexLayout.SHARED.indexName("capture-job", lateNewYearsEve, "acme"));
    assertEquals(
        CaptureJobIndexLayout.SHARED.indexName("capture-job", lateNewYearsEve, "acme"),
        CaptureJobIndexLayout.SHARED.indexName("capture-job", lateNewYearsEve, "sbx-anna"));
  }

  @Test
  void theTenantLayoutKeepsTheNamesItAlwaysHad() {
    assertEquals(
        "capture-job-acme-2025-03",
        CaptureJobIndexLayout.TENANT.indexName("capture-job", OffsetDateTime.parse("2025-03-05T10:00:00+01:00"), "acme"));
  }

  @Test
  void aFreshJobIsInThisMonthOrTheLast() {
    final OffsetDateTime january = OffsetDateTime.parse("2026-01-03T10:00:00Z");
    assertEquals(
        List.of("capture-job-2026-01", "capture-job-2025-12"),
        CaptureJobIndexLayout.SHARED.recentIndices("capture-job", "acme", january));
    assertEquals(
        List.of("capture-job-acme-2026-01", "capture-job-acme-2025-12"),
        CaptureJobIndexLayout.TENANT.recentIndices("capture-job", "acme", january));
  }
}
