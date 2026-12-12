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
package io.openepcis.validation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SensorEventValidatorTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static ObjectNode event(final String eventTime, final String metadataTime, final String reportTime) throws Exception {
    return (ObjectNode) MAPPER.readTree("""
        {"eventTime":"%s","sensorElementList":[{"sensorMetadata":{"startTime":"%s","endTime":"%s"},
         "sensorReport":[{"type":"Temperature","value":1,"uom":"CEL","time":"%s"}]}]}
        """.formatted(eventTime, "2024-01-01T07:00:00Z", metadataTime, reportTime));
  }

  @Test
  void theSameInstantInAnotherOffsetIsNotLater() throws Exception {
    assertEquals(Set.of(), SensorEventValidator.validate(event("2024-01-01T08:00:00Z", "2024-01-01T10:00:00+02:00", "2024-01-01T10:00:00+02:00")));
  }

  @Test
  void aLaterInstantIsRefused() throws Exception {
    assertFalse(SensorEventValidator.validate(event("2024-01-01T10:00:00+02:00", "2024-01-01T08:00:00Z", "2024-01-01T08:00:01Z")).isEmpty());
  }
}
