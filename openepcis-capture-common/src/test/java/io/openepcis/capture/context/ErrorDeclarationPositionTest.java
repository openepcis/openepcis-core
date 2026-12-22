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

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.openepcis.capture.context.delegates.CaptureContextDelegation;
import io.openepcis.capture.context.delegates.CaptureJobStatusMessageDelegate;
import io.openepcis.capture.context.delegates.DocumentCaptureMessageEmitter;
import io.openepcis.capture.context.delegates.ErrorDeclarationNodeDelegate;
import io.openepcis.capture.context.delegates.EventNodeMessageDelegate;
import io.openepcis.capture.context.message.DocumentCaptureMessage;
import io.smallrye.mutiny.Uni;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Error declarations are held back until the rest of the document is read, then sent. Each must
 * still carry its own position in the document: it becomes the event's sequenceInEPCISDoc and
 * the position a refused declaration is reported at. They were numbered again after the last
 * event, so in a document of three events a refused declaration was always reported at 4.
 */
class ErrorDeclarationPositionTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  static Stream<Arguments> documents() {
    return Stream.of(
        Arguments.of("declaration first", List.of(true, false, false)),
        Arguments.of("declaration second", List.of(false, true, false)),
        Arguments.of("declaration third", List.of(false, false, true)),
        Arguments.of("declarations first and third", List.of(true, false, true)),
        Arguments.of("no declaration", List.of(false, false, false)),
        Arguments.of("only declarations", List.of(true, true)));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("documents")
  void everyEventKeepsItsPositionInTheDocument(final String name, final List<Boolean> declarations)
      throws Exception {
    final List<DocumentCaptureMessage> sent = new ArrayList<>();
    final List<Integer> counted = new ArrayList<>();
    final DefaultCaptureContext context = context(sent, counted);

    for (int position = 1; position <= declarations.size(); position++) {
      context.accept(event(position, declarations.get(position - 1)));
    }
    context.onComplete();

    // position -> the serial number the event at that position carries
    final Map<Integer, String> expected = new TreeMap<>();
    for (int position = 1; position <= declarations.size(); position++) {
      expected.put(position, "serial-" + position);
    }
    final Map<Integer, String> actual = new TreeMap<>();
    sent.forEach(m -> actual.put(m.getEventIndex(), serialOf(m)));

    assertEquals(declarations.size(), sent.size(), "one message per event");
    assertEquals(expected, actual, "each message carries its event's position");
    assertEquals(List.of(declarations.size()), counted, "the job counts each event once");
  }

  private static DefaultCaptureContext context(
      final List<DocumentCaptureMessage> sent, final List<Integer> counted) throws Exception {
    final EventNodeMessageDelegate messages = new EventNodeMessageDelegate();
    final DocumentCaptureMessageEmitter emitter = (captureID, message) -> {
      sent.add(message);
      return CompletableFuture.completedFuture(null);
    };
    final CaptureJobStatusMessageDelegate noJobYet = captureID -> Uni.createFrom().nullItem();
    inject(messages, "documentCaptureMessageEmitter", emitter);
    inject(messages, "captureJobStatusMessageDelegate", noJobYet);
    final CaptureContextDelegation delegation =
        new CaptureContextDelegation(null, new ErrorDeclarationNodeDelegate(), messages);
    final DefaultCaptureContext context = new DefaultCaptureContext("application/ld+json", null,
        delegation, (captureID, count) -> {
          counted.add(count.getCount());
          return CompletableFuture.completedFuture(null);
        }, "rollback", Optional.empty(), new AtomicReference<>(), null, "test", null, null);
    context.getEpcisDocumentRef().set((ObjectNode) MAPPER.readTree(
        "{\"@context\":[\"https://ref.gs1.org/standards/epcis/epcis-context.jsonld\"],"
            + "\"type\":\"EPCISDocument\",\"schemaVersion\":\"2.0\",\"epcisBody\":{\"eventList\":[]}}"));
    return context;
  }

  private static ObjectNode event(final int position, final boolean declaration) throws Exception {
    final String errorDeclaration = declaration
        ? ",\"errorDeclaration\":{\"declarationTime\":\"2026-12-03T09:00:00Z\"}"
        : "";
    return (ObjectNode) MAPPER.readTree("{\"type\":\"ObjectEvent\",\"action\":\"OBSERVE\","
        + "\"eventTime\":\"2026-12-01T08:00:00Z\",\"eventTimeZoneOffset\":\"+00:00\","
        + "\"epcList\":[\"https://id.gs1.org/01/09521234003007/21/serial-" + position + "\"]"
        + errorDeclaration + "}");
  }

  private static String serialOf(final DocumentCaptureMessage message) {
    final String document = message.getObjectNodeString();
    final int start = document.indexOf("serial-");
    return document.substring(start, document.indexOf('"', start));
  }

  private static void inject(final Object target, final String name, final Object value)
      throws Exception {
    final Field field = target.getClass().getDeclaredField(name);
    field.setAccessible(true);
    field.set(target, value);
  }
}
