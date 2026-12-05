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
package io.openepcis.capture.context;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.openepcis.capture.context.message.DocumentCaptureMessage;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The message for an event is serialised later, on the Kafka producer's thread, while the parser
 * keeps adding the IDs of the next events. It carried the context's own list, and serialising it
 * failed with a ConcurrentModificationException: the message was lost and the capture job never
 * finished (dev, 2026-12-02).
 */
class EventIDsInTheMessageTest {

  @Test
  @DisplayName("the message keeps the event IDs as they stood when it was made")
  void messageHoldsASnapshot() throws Exception {
    final DefaultCaptureContext context = new DefaultCaptureContext("application/ld+json", null, null,
        null, "rollback", Optional.empty(), new AtomicReference<>(), null, "test", null, null);
    final ObjectMapper mapper = new ObjectMapper();
    context.getEpcisDocumentRef().set((ObjectNode) mapper.readTree(
        "{\"@context\":[\"https://ref.gs1.org/standards/epcis/2.0.0/epcis-context.jsonld\"],"
            + "\"type\":\"EPCISDocument\",\"schemaVersion\":\"2.0\",\"epcisBody\":{\"eventList\":[]}}"));
    final ObjectNode event = (ObjectNode) mapper.readTree(
        "{\"type\":\"ObjectEvent\",\"eventID\":\"urn:uuid:1\",\"action\":\"OBSERVE\","
            + "\"errorDeclaration\":{\"declarationTime\":\"2026-12-05T10:00:00Z\"}}");
    context.getEventIDs().get().add("urn:uuid:1");

    final DocumentCaptureMessage message = context.toDocumentCapturedMessage(event, null, null)
        .await().indefinitely();
    // the parser moves on to the next events while the message waits for the producer
    final Thread parser = new Thread(() -> {
      for (int i = 2; i < 200_000; i++) {
        context.getEventIDs().get().add("urn:uuid:" + i);
      }
    });
    parser.start();
    try {
      // what the serialiser does with the list: walk it
      for (int i = 0; i < 200; i++) {
        assertDoesNotThrow(() -> message.getEventIDs().forEach(String::length));
      }
    } finally {
      parser.join();
    }

    assertEquals(List.of("urn:uuid:1"), message.getEventIDs());
  }

  @Test
  @DisplayName("only an error declaration carries the event IDs; they serve its corrective events")
  void otherEventsCarryNoIDs() throws Exception {
    final DefaultCaptureContext context = new DefaultCaptureContext("application/ld+json", null, null,
        null, "rollback", Optional.empty(), new AtomicReference<>(), null, "test", null, null);
    final ObjectMapper mapper = new ObjectMapper();
    context.getEpcisDocumentRef().set((ObjectNode) mapper.readTree(
        "{\"@context\":[\"https://ref.gs1.org/standards/epcis/2.0.0/epcis-context.jsonld\"],"
            + "\"type\":\"EPCISDocument\",\"schemaVersion\":\"2.0\",\"epcisBody\":{\"eventList\":[]}}"));
    context.getEventIDs().get().add("urn:uuid:1");
    final ObjectNode event = (ObjectNode) mapper.readTree(
        "{\"type\":\"ObjectEvent\",\"eventID\":\"urn:uuid:2\",\"action\":\"OBSERVE\"}");

    final DocumentCaptureMessage message = context.toDocumentCapturedMessage(event, null, null)
        .await().indefinitely();

    assertEquals(List.of(), message.getEventIDs());
  }
}
