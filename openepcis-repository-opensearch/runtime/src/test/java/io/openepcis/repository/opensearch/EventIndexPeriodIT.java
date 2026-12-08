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
package io.openepcis.repository.opensearch;

import io.openepcis.repository.util.EventDocuments;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.openepcis.model.dto.InvalidEPCISEventInfo;
import io.openepcis.model.epcis.ObjectEvent;
import io.openepcis.model.epcis.extension.OpenEPCISExtension;
import io.openepcis.repository.Constants;
import io.openepcis.repository.config.RepositoryConfiguration;
import io.openepcis.repository.model.CapturedByES;
import io.openepcis.repository.model.EPCISEventES;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.apache.hc.core5.http.HttpHost;
import org.eclipse.microprofile.context.ManagedExecutor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.opensearch.client.json.jackson.JacksonJsonpMapper;
import org.opensearch.client.opensearch.OpenSearchAsyncClient;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.FieldValue;
import org.opensearch.client.transport.OpenSearchTransport;
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import io.openepcis.repository.util.EventIndexPeriod;
import io.smallrye.mutiny.Uni;

/**
 * With {@code index-period: year} an event goes to the index of its year, and a recapture is still
 * recognised there; the startup check refuses a store that still holds monthly indices.
 */
class EventIndexPeriodIT {

  private static final DockerImageName IMAGE =
      DockerImageName.parse("opensearchproject/opensearch:2.18.0");
  private static final String YEAR_INDEX = "epcis-event-2026";

  private static GenericContainer<?> opensearch;
  private static OpenSearchClient client;
  private static EventRepositoryImpl repository;
  private static RepositoryConfiguration config;

  @BeforeAll
  static void start() throws IOException {
    Assumptions.assumeTrue(dockerAvailable(), "no container runtime available, skipping");
    opensearch =
        new GenericContainer<>(IMAGE)
            .withExposedPorts(9200)
            .withEnv("discovery.type", "single-node")
            .withEnv("DISABLE_SECURITY_PLUGIN", "true")
            .withEnv("DISABLE_INSTALL_DEMO_CONFIG", "true")
            .withEnv("OPENSEARCH_JAVA_OPTS", "-Xms512m -Xmx512m")
            .waitingFor(Wait.forHttp("/").forStatusCode(200))
            .withStartupTimeout(Duration.ofMinutes(5));
    opensearch.start();
    final OpenSearchTransport transport =
        ApacheHttpClient5TransportBuilder.builder(
                new HttpHost("http", opensearch.getHost(), opensearch.getMappedPort(9200)))
            .setMapper(
                new JacksonJsonpMapper(
                    new ObjectMapper()
                        .findAndRegisterModules()
                        .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)))
            .build();
    client = new OpenSearchClient(transport);
    final String mappings;
    try (InputStream in =
        EventIndexPeriodIT.class.getResourceAsStream("/templates/opensearch-indices/epcis-event-template.json")) {
      final ObjectMapper json = new ObjectMapper();
      mappings = json.writeValueAsString(json.readTree(in).get("mappings"));
    }
    client.indices().create(c -> c.index(YEAR_INDEX).mappings(m -> m.withJson(new StringReader(mappings))).aliases("epcis-event", a -> a));

    config = mock(RepositoryConfiguration.class, RETURNS_DEEP_STUBS);
    when(config.epcis().event().index()).thenReturn("epcis-event");
    when(config.epcis().event().indexPeriod()).thenReturn(EventIndexPeriod.YEAR);
    repository = new EventRepositoryImpl(config, null);
    repository.superUserAsyncClient = new OpenSearchAsyncClient(transport);
  }

  @AfterAll
  static void stop() {
    if (opensearch != null) {
      opensearch.stop();
    }
  }

  private static boolean dockerAvailable() {
    try {
      return DockerClientFactory.instance().isDockerAvailable();
    } catch (RuntimeException e) {
      return false;
    }
  }

  private static ObjectEvent event(final String hash, final OffsetDateTime eventTime) {
    final ObjectEvent event = new ObjectEvent();
    event.setType("ObjectEvent");
    event.setEventID(hash);
    event.setEventTime(eventTime);
    event.setEventTimeZoneOffset("+00:00");
    event.setRecordTime(OffsetDateTime.now());
    event.setAction(io.openepcis.model.epcis.Action.OBSERVE);
    event.setEpcList(List.of("urn:epc:id:sgtin:9521234.000300." + Math.abs(hash.hashCode())));
    final OpenEPCISExtension extension = new OpenEPCISExtension();
    extension.setHash(hash);
    extension.setSequenceInEPCISDoc(1);
    event.setOpenEPCISExtension(extension);
    return event;
  }

  private static Uni<Boolean> save(final ObjectEvent event, final String captureID, final List<InvalidEPCISEventInfo> invalid) {
    event.getOpenEPCISExtension().setCaptureID(captureID);
    final Map<String, Object> metadata =
        new HashMap<>(Map.of("capturedBy", Map.of("defaultGroup", "acme", "userID", "acme-user")));
    return repository.bulkSaveOrUpdate(
        List.of(event), invalid, false, captureID, ZonedDateTime.now(), metadata, "acme", List.of(), false);
  }

  private static long documents(final String index) throws IOException {
    client.indices().refresh(r -> r.index(index));
    return client.count(c -> c.index(index)).count();
  }

  @Test
  @DisplayName("events of one year share its index, and a recapture there is a duplicate")
  void oneIndexPerYearAndRecapturesAreRecognised() throws IOException {
    final List<InvalidEPCISEventInfo> invalid = new ArrayList<>();
    assertTrue(save(event("ni:///sha-256;y1?ver=CBV2.0", OffsetDateTime.parse("2026-03-05T10:00:00Z")), "c1", invalid)
        .await().atMost(Duration.ofSeconds(30)), "saved: " + invalid);
    assertTrue(save(event("ni:///sha-256;y2?ver=CBV2.0", OffsetDateTime.parse("2026-10-15T10:00:00Z")), "c1", invalid)
        .await().atMost(Duration.ofSeconds(30)), "saved: " + invalid);
    assertEquals(2, documents(YEAR_INDEX), "March and October in the year's index");
    assertFalse(client.indices().exists(e -> e.index("epcis-event-2026-03")).value(), "no monthly index");

    final List<InvalidEPCISEventInfo> again = new ArrayList<>();
    assertThrows(RuntimeException.class,
        () -> save(event("ni:///sha-256;y1?ver=CBV2.0", OffsetDateTime.parse("2026-03-05T10:00:00Z")), "c2", again)
            .await().atMost(Duration.ofSeconds(30)));
    assertEquals(1, again.size(), "the recapture is the one error: " + again);
    assertEquals("Duplicate EPCIS Event", again.get(0).getDetail());
    assertEquals(2, documents(YEAR_INDEX), "still two documents");
  }

  @Test
  @DisplayName("the startup check refuses open indices of the other period and lets closed ones be")
  void theStartupCheckRefusesMixedPeriods() throws IOException {
    final EventIndexLayoutCheck check = new EventIndexLayoutCheck();
    check.client = client;
    check.configuration = config;
    check.onStart(null); // only the year index: passes

    client.indices().create(c -> c.index("epcis-event-2025-11"));
    try {
      final IllegalStateException refused = assertThrows(IllegalStateException.class, () -> check.onStart(null));
      assertTrue(refused.getMessage().contains("epcis-event-2025-11"), refused.getMessage());
      // closed, as a migration leaves the old indices for a fallback: no longer in the way
      client.indices().close(c -> c.index("epcis-event-2025-11"));
      check.onStart(null);
    } finally {
      client.indices().delete(d -> d.index("epcis-event-2025-11"));
    }
  }
}
