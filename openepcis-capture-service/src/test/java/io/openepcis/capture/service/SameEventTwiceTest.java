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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.openepcis.capture.rules.EventRuleEngine;
import io.openepcis.constants.CBVVersion;
import io.openepcis.custom.extension.validators.UserExtensionValidator;
import io.openepcis.eventhash.EventHashGenerator;
import io.openepcis.model.dto.InvalidEPCISEventInfo;
import io.openepcis.model.epcis.constants.CommonConstants;
import io.openepcis.repository.api.QueryRepository;
import io.openepcis.repository.model.CapturedByES;
import io.openepcis.repository.model.EPCISEventES;
import io.openepcis.repository.model.MetadataES;
import io.openepcis.validation.service.JsonSchemaValidator;
import io.smallrye.mutiny.Uni;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A client that gets no answer sends the unchanged document again, possibly days later. The
 * repository must recognise it by its content hash alone: the hash, and with it the document id
 * (EventDocuments), is the same, and the second capture by the same tenant is reported as a
 * duplicate instead of being stored twice.
 */
class SameEventTwiceTest {

  private static final String TENANT = "sbx-consumer";

  /** A consumer observation with its own extension field, as the app's outbox would send it. */
  private static String document(final String recordTime) {
    return """
        {
          "@context": [
            "https://ref.gs1.org/standards/epcis/epcis-context.jsonld",
            {"consumer": "https://ref.openepcis.org/extensions/consumer/"}
          ],
          "type": "EPCISDocument",
          "schemaVersion": "2.0",
          "creationDate": "2026-12-13T09:00:00Z",
          "epcisBody": {
            "eventList": [
              {
                "type": "ObjectEvent",
                "eventID": "urn:uuid:6b7e3c1a-4c2f-4e8a-9a3d-0f1e2d3c4b5a",
                "eventTime": "2026-12-13T08:59:12.345Z",
                "eventTimeZoneOffset": "+01:00",
                "recordTime": "%s",
                "epcList": ["https://id.epc.is/01/04012345000016/21/4711"],
                "action": "OBSERVE",
                "bizStep": "receiving",
                "consumer:actorRef": "3f0c8f9e-1d2b-4a5c-8e7f-6a5b4c3d2e1f"
              }
            ]
          }
        }
        """
        .formatted(recordTime);
  }

  private static String hash(final String json) {
    final EventHashGenerator generator =
        new EventHashGenerator(CBVVersion.fromString("2.0.0").orElseThrow());
    try {
      return generator
          .fromJson(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)), "sha-256")
          .collect()
          .first()
          .await()
          .indefinitely();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  @DisplayName("the unchanged document sent again days later has the same hash")
  void sameHashAfterDays() {
    final String first = hash(document("2026-12-13T09:00:01Z"));
    final String again = hash(document("2026-12-16T17:42:00Z"));

    assertTrue(first.startsWith("ni:///sha-256;"), first);
    assertTrue(first.endsWith("?ver=CBV2.0"), first);
    assertEquals(first, again, "recordTime is not part of the content hash");
  }

  @Test
  @DisplayName("a changed statement or another person's observation is another event: another hash")
  void changedContentChangesTheHash() {
    final String original = hash(document("2026-12-13T09:00:01Z"));
    assertNotEquals(
        original, hash(document("2026-12-13T09:00:01Z").replace("\"OBSERVE\"", "\"ADD\"")));
    assertNotEquals(
        original,
        hash(
            document("2026-12-13T09:00:01Z")
                .replace(
                    "3f0c8f9e-1d2b-4a5c-8e7f-6a5b4c3d2e1f", "9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d")),
        "the extension field is part of the hash, so two people never share one document");
  }

  @Test
  @DisplayName("the retry by the same tenant under a new capture is refused as a duplicate")
  void retryIsDeduplicated() {
    final String hash = hash(document("2026-12-13T09:00:01Z"));
    final String retried = hash(document("2026-12-16T17:42:00Z"));

    final EPCISEventES stored = new EPCISEventES();
    stored.setHash(hash);
    stored.setCaptureID("capture-1");
    stored.setSequenceInEPCISDoc(1);
    stored.setMetadata(
        MetadataES.builder()
            .capturedBy(
                new ArrayList<>(
                    List.of(
                        CapturedByES.builder()
                            .captureID("capture-1")
                            .defaultGroup(TENANT)
                            .userID("consumer-user")
                            .build())))
            .build());

    final QueryRepository repository = mock(QueryRepository.class);
    when(repository.getEPCISEventESFromHash(any())).thenReturn(Uni.createFrom().item(stored));
    final EPCISEventValidationService service =
        new EPCISEventValidationService(
            mock(JsonSchemaValidator.class),
            repository,
            mock(UserExtensionValidator.class),
            new SimpleMeterRegistry(),
            EventRuleEngine.of(List.of()));

    final Map<String, Object> metadata =
        new HashMap<>(
            Map.of(
                CommonConstants.CAPTURED_BY,
                Map.of("defaultGroup", TENANT, "userID", "consumer-user")));
    final List<InvalidEPCISEventInfo> invalid = new ArrayList<>();
    service
        .checkDuplicateEventsFromHash(new String[] {retried}, invalid, 1, metadata, "capture-2")
        .await()
        .indefinitely();

    assertEquals(1, invalid.size());
    assertEquals("Duplicate EPCIS Event", invalid.getFirst().getDetail());
    assertEquals(List.of(1), invalid.getFirst().getSequenceInEPCISDoc());
  }
}
