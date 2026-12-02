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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.openepcis.model.dto.InvalidEPCISEventInfo;
import io.smallrye.mutiny.Multi;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code POST /events/validate} read its body through a blocking stream. A body above the
 * 10 KB input buffer that arrived in several pieces with gaps between them, as it does behind a
 * proxy, parked the request for good: no thread worked on it, the gateway gave up after 15 s
 * (dev, 2026-12-02). The streamed variant takes each piece as it comes.
 */
class ValidationOfAStreamedBodyTest {

  private static final int EVENTS = 80;

  @Test
  @DisplayName("a document that arrives in small pieces with pauses is validated event by event")
  void bodyInSmallPiecesWithPauses() {
    final AtomicInteger validated = new AtomicInteger();
    final CaptureJSONEventService service = service(validated);

    final byte[] document = document(EVENTS);
    assertTrue(document.length > 10 * 1024, "larger than the 10 KB input buffer");
    final List<ByteBuffer> pieces = new ArrayList<>();
    for (int i = 0; i < document.length; i += 1400) {
      pieces.add(ByteBuffer.wrap(document, i, Math.min(1400, document.length - i)).slice());
    }
    // one piece every 5 ms on a timer thread, as a socket delivers them
    final Multi<ByteBuffer> body = Multi.createFrom().ticks().every(Duration.ofMillis(5))
        .select().first(pieces.size())
        .map(tick -> pieces.get(tick.intValue()));

    final List<InvalidEPCISEventInfo> verdict = service.validateCaptureDocument(body)
        .await().atMost(Duration.ofSeconds(20));

    assertEquals(EVENTS, validated.get(), "every event of the document was validated");
    assertTrue(verdict.isEmpty(), "and the verdict reports nothing wrong");
  }

  @Test
  @DisplayName("the whole document in one piece gives the same verdict")
  void bodyInOnePiece() {
    final AtomicInteger validated = new AtomicInteger();
    final List<InvalidEPCISEventInfo> verdict = service(validated)
        .validateCaptureDocument(Multi.createFrom().item(ByteBuffer.wrap(document(EVENTS))))
        .await().atMost(Duration.ofSeconds(20));
    assertEquals(EVENTS, validated.get());
    assertTrue(verdict.isEmpty());
  }

  private static CaptureJSONEventService service(AtomicInteger validated) {
    final EPCISEventValidationService validation = mock(EPCISEventValidationService.class);
    when(validation.validateEvent(any(), any(), any(), anyMap(), anyString(), anyList(), anyInt(),
            anyList(), anyBoolean(), anyMap()))
        .thenAnswer(inv -> {
          validated.incrementAndGet();
          return io.smallrye.mutiny.Uni.createFrom().item(inv.<List<InvalidEPCISEventInfo>>getArgument(5));
        });
    final CaptureConfigurationService config = mock(CaptureConfigurationService.class);
    when(config.bufferSize()).thenReturn(8192);
    final CaptureJSONEventService service = new CaptureJSONEventService();
    service.objectMapper = new ObjectMapper();
    service.eventValidationService = validation;
    service.captureConfigService = config;
    service.cbvVersion = "2.0.0";
    service.init();
    return service;
  }

  private static byte[] document(int events) {
    final StringBuilder json = new StringBuilder()
        .append("{\"@context\":[\"https://ref.gs1.org/standards/epcis/2.0.0/epcis-context.jsonld\"],")
        .append("\"type\":\"EPCISDocument\",\"schemaVersion\":\"2.0\",")
        .append("\"creationDate\":\"2026-12-02T10:00:00Z\",\"epcisBody\":{\"eventList\":[");
    for (int i = 0; i < events; i++) {
      if (i > 0) {
        json.append(',');
      }
      json.append("{\"type\":\"ObjectEvent\",\"eventTime\":\"2026-12-02T10:00:00Z\",")
          .append("\"eventTimeZoneOffset\":\"+00:00\",\"action\":\"OBSERVE\",\"bizStep\":\"inspecting\",")
          .append("\"epcList\":[\"https://id.gs1.org/01/09521234000006/21/").append(i).append("\"]}");
    }
    return json.append("]}}").toString().getBytes(StandardCharsets.UTF_8);
  }
}
