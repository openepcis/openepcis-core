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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.openepcis.capture.context.CaptureContext;
import io.openepcis.capture.context.StorageService;
import io.openepcis.repository.api.EventRepository;
import org.mockito.InOrder;
import java.util.concurrent.ConcurrentHashMap;
import io.openepcis.reactive.publisher.ObjectNodePublisher;
import io.openepcis.model.epcis.exception.CaptureLimitExceededException;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.eclipse.microprofile.context.ManagedExecutor;
import org.junit.jupiter.api.Test;

/**
 * {@code POST /capture} read its body through a blocking stream and a pipe with a thread of its
 * own. The streamed variant spools the body without blocking and hands storage and parser each a
 * stream over the file.
 */
class CaptureOfAStreamedBodyTest {

  private static final int EVENTS = 80;

  @Test
  @DisplayName("storage gets the whole document and the parser emits every event, from a body in pieces")
  void bodyInPieces() throws Exception {
    final AtomicReference<byte[]> stored = new AtomicReference<>();
    final StorageService storage = mock(StorageService.class);
    when(storage.documentUpload(any(CaptureContext.class), any(InputStream.class))).thenAnswer(inv -> {
      try (InputStream in = inv.getArgument(1)) {
        stored.set(in.readAllBytes());
      }
      return Uni.createFrom().item(inv.<CaptureContext>getArgument(0));
    });
    final CaptureContext context = context();
    final byte[] document = StreamedTestDocument.json(EVENTS);

    service(storage, 1e9).captureDocument(inPieces(document), context)
        .await().atMost(Duration.ofSeconds(20));

    assertArrayEquals(document, stored.get(), "storage got the document byte for byte");
    final ObjectNodePublisher<? extends ObjectNode> publisher = context.getObjectNodePublisher().get();
    assertNotNull(publisher, "the parser was handed to the context");
    final List<JsonNode> nodes = new ArrayList<>(Multi.createFrom().publisher(publisher)
        .collect().asList().await().atMost(Duration.ofSeconds(20)));
    assertEquals(EVENTS, nodes.stream().filter(n -> "ObjectEvent".equals(n.path("type").asText())).count(),
        "and the parser reads every event from its own stream");
  }

  @Test
  @DisplayName("the job is written as running before the capture is answered and before the parser starts")
  void jobWrittenBeforeTheAnswer() {
    final StorageService storage = mock(StorageService.class);
    when(storage.documentUpload(any(CaptureContext.class), any(InputStream.class))).thenAnswer(inv -> {
      try (InputStream in = inv.getArgument(1)) {
        in.readAllBytes();
      }
      return Uni.createFrom().item(inv.<CaptureContext>getArgument(0));
    });
    final EventRepository repository = mock(EventRepository.class);
    when(repository.saveCaptureJob(any(), any(), any(), any(), any())).thenReturn(Uni.createFrom().item("capture-1"));
    final CaptureContext context = context();

    service(storage, 1e9, repository).captureDocument(inPieces(StreamedTestDocument.json(3)), context)
        .await().atMost(Duration.ofSeconds(20));

    final InOrder order = inOrder(storage, repository);
    order.verify(storage).documentUpload(any(CaptureContext.class), any(InputStream.class));
    order.verify(repository).saveCaptureJob(any(), eq("capture-1"), any(), eq("test"), any());
    order.verify(storage).publishToContext(any(), any(), any());
  }

  @Test
  @DisplayName("a body above the size limit is refused before anything is stored, also without a Content-Length")
  void aboveTheLimit() {
    final StorageService storage = mock(StorageService.class);
    final byte[] document = StreamedTestDocument.json(EVENTS);

    final Throwable failure = assertThrows(Throwable.class,
        () -> service(storage, 4096d).captureDocument(inPieces(document), context())
            .await().atMost(Duration.ofSeconds(20)));

    assertInstanceOf(CaptureLimitExceededException.class,
        failure instanceof CaptureLimitExceededException ? failure : failure.getCause());
    verify(storage, never()).documentUpload(any(CaptureContext.class), any(InputStream.class));
  }

  private static Multi<ByteBuffer> inPieces(byte[] document) {
    final List<ByteBuffer> pieces = new ArrayList<>();
    for (int i = 0; i < document.length; i += 1400) {
      pieces.add(ByteBuffer.wrap(document, i, Math.min(1400, document.length - i)).slice());
    }
    // Stop the ticks before buffering them: buffered first, they kept coming while a slow consumer
    // (the arm64 image build) waited, and the buffer overflowed.
    return Multi.createFrom().ticks().every(Duration.ofMillis(2))
        .select().first(pieces.size())
        .onOverflow().buffer(pieces.size())
        .map(tick -> pieces.get(tick.intValue()));
  }

  private static CaptureContext context() {
    final CaptureContext context = mock(CaptureContext.class);
    final AtomicReference<ObjectNodePublisher<? extends ObjectNode>> publisher = new AtomicReference<>();
    when(context.getObjectNodePublisher()).thenReturn(publisher);
    when(context.getDefaultGroup()).thenReturn("test");
    when(context.getCaptureID()).thenReturn("capture-1");
    when(context.getMetadata()).thenReturn(new AtomicReference<>(new ConcurrentHashMap<>()));
    when(context.getFinishedAt()).thenReturn(new AtomicReference<>());
    return context;
  }

  private static CaptureJSONEventService service(StorageService storage, double sizeLimit) {
    final EventRepository repository = mock(EventRepository.class);
    when(repository.saveCaptureJob(any(), any(), any(), any(), any())).thenReturn(Uni.createFrom().item("capture-1"));
    return service(storage, sizeLimit, repository);
  }

  private static CaptureJSONEventService service(StorageService storage, double sizeLimit, EventRepository repository) {
    final CaptureConfigurationService config = mock(CaptureConfigurationService.class);
    when(config.bufferSize()).thenReturn(8192);
    when(config.fileSizeLimit()).thenReturn(sizeLimit);
    final CaptureJSONEventService service = new CaptureJSONEventService();
    service.objectMapper = new ObjectMapper();
    service.captureConfigService = config;
    service.storageService = storage;
    service.reactiveRepository = repository;
    service.captureMetrics = mock(CaptureMetrics.class);
    // the syntax check runs off the I/O thread; here on the caller's thread
    final ManagedExecutor inline = mock(ManagedExecutor.class);
    org.mockito.Mockito.doAnswer(call -> {
      ((Runnable) call.getArgument(0)).run();
      return null;
    }).when(inline).execute(org.mockito.ArgumentMatchers.any(Runnable.class));
    service.managedExecutor = inline;
    service.cbvVersion = "2.0.0";
    service.init();
    return service;
  }
}
