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
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.openepcis.query.data.QueryParam;
import io.openepcis.query.data.QueryParamName;
import io.openepcis.query.data.TypeQueryParam;
import io.openepcis.query.factory.EqFilter;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** EQ_source_type, EQ_destination_type, EQ_bizTransaction_type: EPCIS 2.0 section 8.2.7.1. */
class TypedEntryQueryParamTest {

  @ParameterizedTest
  @CsvSource({
    "EQ_source_owning_party, owning_party, EQ_source_type",
    "EQ_source_possessing_party, possessing_party, EQ_source_type",
    "EQ_destination_location, location, EQ_destination_type",
    "EQ_source_urn:epcglobal:cbv:sdt:owning_party, urn:epcglobal:cbv:sdt:owning_party, EQ_source_type",
    "EQ_destination_https://ref.gs1.org/cbv/SDT-location, https://ref.gs1.org/cbv/SDT-location, EQ_destination_type",
    "EQ_bizTransaction_po, po, EQ_bizTransaction_type",
    "EQ_bizTransaction_urn:epcglobal:cbv:btt:desadv, urn:epcglobal:cbv:btt:desadv, EQ_bizTransaction_type"
  })
  @DisplayName("The type is the rest of the name, in the notation the client wrote")
  void typeFromTheName(final String name, final String type, final String family) {
    assertEquals(QueryParamName.valueOf(family), new QueryParam(name, List.of("x")).getQueryParamName());
    assertEquals(type, new TypeQueryParam(name, List.of("x"), "", name).getTypeValue());
  }

  @Test
  @DisplayName("Type and value must hold for the same entry of the list")
  void typeAndValueInOneEntry() throws Exception {
    final String name = "EQ_source_owning_party";
    final TypeQueryParam param = new TypeQueryParam(name, List.of("urn:epc:id:pgln:9521234.00001"), "urn:epcglobal:cbv:sdt:", name);
    param.setQueryParamName(QueryParamName.EQ_source_type);
    final String json = new ObjectMapper().writeValueAsString(new EqFilter(param).getQuery().build());
    // one nested query on sourceList whose bool has two must clauses: the type and the value
    assertTrue(json.matches(".*\"nested\":\\{.*\"path\":\"sourceList\".*"), json);
    assertTrue(json.contains("\"must\""), json);
    // the bare word and its URN form: events stored before asBareString was filled have asURN only
    assertTrue(json.contains("{\"terms\":{\"sourceList.type.asBareString\":[\"owning_party\",\"urn:epcglobal:cbv:sdt:owning_party\"]}}"), json);
    assertTrue(json.contains("{\"terms\":{\"sourceList.type.asURN\":[\"owning_party\",\"urn:epcglobal:cbv:sdt:owning_party\"]}}"), json);
    assertTrue(json.contains("{\"terms\":{\"sourceList.source.asURN\":[\"urn:epc:id:pgln:9521234.00001\"]}}"), json);
    assertTrue(!json.contains("sdt::"), json);
  }
}
