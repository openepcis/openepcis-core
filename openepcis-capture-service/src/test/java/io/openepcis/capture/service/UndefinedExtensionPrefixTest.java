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
package io.openepcis.capture.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.openepcis.capture.rules.EventRuleEngine;
import io.openepcis.capture.service.test.config.ServiceTestConfig;
import io.openepcis.custom.extension.validators.UserExtensionValidator;
import io.openepcis.model.dto.InvalidEPCISEventInfo;
import io.openepcis.model.epcis.EPCISEvent;
import io.openepcis.model.epcis.UserExtensionField;
import io.openepcis.model.epcis.constants.CommonConstants;
import io.openepcis.repository.api.QueryRepository;
import io.openepcis.validation.service.JsonSchemaValidator;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * An extension field whose namespace prefix the document's @context does not define (seen
 * 2026-12-14: {@code schema:softwareVersion} inside {@code gs1:masterDataAvailableFor}). Validation
 * only looked at the event's own top-level keys, so the dry run and the capture validation passed;
 * persisting resolved the nested key, threw outside the extraction's error handling, and the event
 * was never stored while the capture job had no error for it.
 */
class UndefinedExtensionPrefixTest {

  private static final ObjectMapper MAPPER = ServiceTestConfig.objectMapper();

  /** The event that was lost, without an eventID like the original. */
  private static final String EVENT =
      """
      {"type":"ObjectEvent","eventTime":"2026-12-14T15:41:21+01:00","eventTimeZoneOffset":"+01:00",
       "action":"ADD","bizStep":"commissioning","disposition":"active",
       "epcList":["https://id.gs1.org/01/09521234543213/21/2026-001"],
       "readPoint":{"id":"https://id.gs1.org/414/9521234000006"},
       "bizLocation":{"id":"https://id.gs1.org/414/9521234000006"},
       "gs1:masterDataAvailableFor":[{"id":"https://id.gs1.org/01/09521234543213/21/2026-001",
                                      "schema:softwareVersion":"1.0.1 (21)"}]}
      """;

  private static final Map<String, Object> SCHEMA_DECLARED = Map.of("schema", "https://schema.org/");

  private static ObjectNode event(final String json) throws Exception {
    return (ObjectNode) MAPPER.readTree(json);
  }

  private static List<InvalidEPCISEventInfo> validate(
      final ObjectNode event, final Map<String, Object> context) {
    final EPCISEventValidationService service =
        new EPCISEventValidationService(
            mock(JsonSchemaValidator.class),
            mock(QueryRepository.class),
            mock(UserExtensionValidator.class),
            new SimpleMeterRegistry(),
            EventRuleEngine.of(List.of()));
    service.duplicateHashSearch = false;
    return service
        .validateEvent(
            event, event, new String[] {"ni:///sha-256;0000?ver=CBV2.0"}, context, "capture-1",
            new ArrayList<>(), 1, List.of(), false, Map.of())
        .await()
        .atMost(Duration.ofSeconds(10));
  }

  @Test
  @DisplayName("validation refuses the lost event, naming the prefix and the field")
  void undefinedNestedPrefixIsRefused() throws Exception {
    final List<InvalidEPCISEventInfo> report = validate(event(EVENT), Map.of());

    assertEquals(1, report.size(), report.toString());
    final InvalidEPCISEventInfo entry = report.get(0);
    assertEquals(CommonConstants.CAPTURE_VALIDATION_EXCEPTION, entry.getType());
    assertEquals(400, entry.getStatus());
    assertEquals(List.of(1), entry.getSequenceInEPCISDoc());
    assertTrue(entry.getDetail().contains("'schema'"), entry.getDetail());
    assertTrue(
        entry.getDetail().contains("gs1:masterDataAvailableFor[0].schema:softwareVersion"),
        entry.getDetail());
  }

  @Test
  @DisplayName("the same event passes once the document declares the prefix")
  void declaredNestedPrefixPasses() throws Exception {
    assertEquals(List.of(), validate(event(EVENT), SCHEMA_DECLARED));
  }

  @Test
  @DisplayName("an undefined prefix in ILMD and in the read point is refused as well")
  void otherPlacesAreChecked() throws Exception {
    final ObjectNode inIlmd = event(EVENT);
    inIlmd.remove("gs1:masterDataAvailableFor");
    inIlmd.putObject("ilmd").putObject("ex:batch").put("ex:size", 3);
    final List<InvalidEPCISEventInfo> ilmd = validate(inIlmd, Map.of());
    assertEquals(1, ilmd.size(), ilmd.toString());
    assertTrue(ilmd.get(0).getDetail().contains("ilmd.ex:batch"), ilmd.get(0).getDetail());

    final ObjectNode inReadPoint = event(EVENT);
    inReadPoint.remove("gs1:masterDataAvailableFor");
    ((ObjectNode) inReadPoint.get("readPoint")).put("ex:dock", "7");
    final List<InvalidEPCISEventInfo> readPoint = validate(inReadPoint, Map.of());
    assertEquals(1, readPoint.size(), readPoint.toString());
    assertTrue(readPoint.get(0).getDetail().contains("readPoint.ex:dock"), readPoint.get(0).getDetail());
  }

  @Test
  @DisplayName("persisting records the failed extraction for the event instead of throwing it away")
  void persistenceRecordsTheExtractionFailure() throws Exception {
    final ObjectNode eventNode = event(EVENT);
    final EPCISEvent epcisEvent = MAPPER.treeToValue(eventNode, EPCISEvent.class);
    epcisEvent.getOpenEPCISExtension().setSequenceInEPCISDoc(1);
    final List<InvalidEPCISEventInfo> invalidEventsInfo = new ArrayList<>();
    final EPCISEventPersistenceService persistence =
        new EPCISEventPersistenceService(null, null, MAPPER, null, null);

    assertDoesNotThrow(
        () ->
            persistence.setUserExtensionsForAll(
                epcisEvent, eventNode, Map.of(), new HashSet<UserExtensionField>(), invalidEventsInfo));

    assertEquals(1, invalidEventsInfo.size(), invalidEventsInfo.toString());
    assertEquals(400, invalidEventsInfo.get(0).getStatus());
    assertEquals(List.of(1), invalidEventsInfo.get(0).getSequenceInEPCISDoc());
    assertTrue(
        invalidEventsInfo.get(0).getDetail().contains("'schema'"), invalidEventsInfo.get(0).getDetail());
  }
}
