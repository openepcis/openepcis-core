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
package io.openepcis.repository.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.openepcis.model.epcis.SensorReport;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;

class SensorReportESTest {

  static final String WGS84 = "http://www.opengis.net/def/crs/EPSG/0/4326";

  @Test
  void positionKeepsItsCoordinateReferenceSystem() throws Exception {
    final SensorReport latitude = SensorReport.builder()
        .type(URI.create("https://ref.gs1.org/voc/Angle"))
        .component("latitude").value(51.639246).uom("DD")
        .coordinateReferenceSystem(WGS84)
        .bizRules("https://example.com/rules/position")
        .build();
    final SensorReportES stored = new SensorReportES(latitude, List.of());
    assertEquals(WGS84, stored.getCoordinateReferenceSystem());
    assertEquals(WGS84, stored.getCoreModel().getCoordinateReferenceSystem());
    assertEquals("https://example.com/rules/position", stored.getCoreModel().getBizRules());
  }
}
