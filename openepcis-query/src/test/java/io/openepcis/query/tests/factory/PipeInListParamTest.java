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
package io.openepcis.query.tests.factory;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.openepcis.query.factory.QueryParamMapper;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * List values are separated by "|" (EPCIS 2.0 12.8.5) also when the REST layer hands the
 * parameter over as a list, and a comma stays part of the value.
 */
class PipeInListParamTest {

  private static Object value(final String name, final Object value) {
    return new QueryParamMapper(true, null, Optional.empty()).apply(Map.entry(name, value)).getValue();
  }

  @Test
  @DisplayName("a typed parameter given as a list splits its pipe-separated values")
  void typedParameterAsList() {
    assertEquals(List.of("urn:example:po:1", "urn:example:po:2"), value("EQ_bizTransaction_po", List.of("urn:example:po:1|urn:example:po:2")));
  }

  @Test
  @DisplayName("a plain list parameter given as text splits at the pipe")
  void plainParameterAsText() {
    assertEquals(List.of("urn:epc:id:sgtin:9521234.000001.A,B", "urn:epc:id:sgtin:9521234.000001.C"),
        ((List<?>) value("MATCH_epc", "urn:epc:id:sgtin:9521234.000001.A,B|urn:epc:id:sgtin:9521234.000001.C")).subList(0, 2));
  }

  @Test
  @DisplayName("a comma is part of the value")
  void commaStays() {
    assertEquals(List.of("urn:example:po:1,2"), value("EQ_bizTransaction_po", List.of("urn:example:po:1,2")));
  }
}
