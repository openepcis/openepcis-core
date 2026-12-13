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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.openepcis.core.exception.ResourceNotFoundException;
import io.openepcis.model.dto.CaptureJob;
import io.openepcis.model.dto.CaptureJobPageResult;
import io.openepcis.model.dto.CaptureJobStatusMessage;
import io.openepcis.model.dto.InvalidEPCISEventInfo;
import io.openepcis.repository.api.KeyValueRepository;
import io.openepcis.repository.config.RepositoryConfiguration;
import io.openepcis.repository.opensearch.configuration.OpenSearchInitializer;
import io.openepcis.repository.util.CaptureJobIndexLayout;
import io.openepcis.repository.util.EventIndexPeriod;
import io.openepcis.service.api.UserDetailsExtractor;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.identity.SecurityIdentity;
import io.smallrye.mutiny.Uni;
import jakarta.enterprise.inject.Instance;
import java.io.IOException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.apache.hc.core5.http.HttpHost;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.opensearch.client.json.jackson.JacksonJsonpMapper;
import org.opensearch.client.opensearch.OpenSearchAsyncClient;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.Conflicts;
import org.opensearch.client.opensearch._types.FieldValue;
import org.opensearch.client.transport.OpenSearchTransport;
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/**
 * Capture jobs of all tenants in one index a month: written there, read back by status and by
 * listing, and never shown to another tenant. The index comes from the application's own
 * template and pipeline, installed the way a start installs them.
 *
 * <p>No security plugin here: what holds the tenants apart in these tests is the filter of the
 * repository alone. Document-level security of an edition sits on top of it, on the same field.
 */
class CaptureJobSharedIndexIT {

  private static final DockerImageName IMAGE =
      DockerImageName.parse("opensearchproject/opensearch:2.18.0");
  private static final Duration WAIT = Duration.ofSeconds(30);
  private static final String ACME = "acme";
  private static final String SANDBOX = "sbx-anna";

  private static GenericContainer<?> opensearch;
  private static OpenSearchClient client;
  private static EventRepositoryImpl repository;
  private static QueryRepositoryImpl queries;
  private static RepositoryConfiguration config;
  /** The tenant of the caller, as the edition's UserDetailsExtractor would read it from the token. */
  private static final AtomicReference<String> caller = new AtomicReference<>();

  @BeforeAll
  @SuppressWarnings("unchecked")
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
    // the mapper of the application: dates as text, unknown properties ignored
    final ObjectMapper mapper =
        new ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    final OpenSearchTransport transport =
        ApacheHttpClient5TransportBuilder.builder(
                new HttpHost("http", opensearch.getHost(), opensearch.getMappedPort(9200)))
            .setMapper(new JacksonJsonpMapper(mapper))
            .build();
    client = new OpenSearchClient(transport);
    final OpenSearchAsyncClient async = new OpenSearchAsyncClient(transport);

    final OpenSearchConfig templates = mock(OpenSearchConfig.class, RETURNS_DEEP_STUBS);
    final String resources = "/templates/opensearch-indices/";
    when(templates.pipelines().addMetaDataPipeline()).thenReturn(resources + "add-metadata-pipeline.json");
    when(templates.templates().captureJob()).thenReturn(resources + "capture-job-template.json");
    when(templates.templates().epcisEvent()).thenReturn(resources + "epcis-event-template.json");
    when(templates.templates().epc()).thenReturn(resources + "epc-template.json");
    when(templates.templates().epcisQuery()).thenReturn(resources + "epcis-query-template.json");
    when(templates.templates().epcisSubscription()).thenReturn(resources + "epcis-subscription-template.json");
    when(templates.templates().epcisPercolatorQueries()).thenReturn(resources + "epcis-percolator-queries-template.json");
    when(templates.templates().numberOfReplicas()).thenReturn(Optional.of(0));
    final OpenSearchInitializer initializer = new OpenSearchInitializer(client, new ObjectMapper(), templates);
    initializer.createIngestPipeline();
    initializer.createTemplates();

    config = mock(RepositoryConfiguration.class, RETURNS_DEEP_STUBS);
    when(config.capture().job().index()).thenReturn("capture-job");
    when(config.capture().job().timeout()).thenReturn(WAIT);
    when(config.epcis().event().index()).thenReturn("epcis-event");
    when(config.epcis().event().indexPeriod()).thenReturn(EventIndexPeriod.MONTH);
    when(config.epcis().nextPageTokenTTL()).thenReturn("60s");
    when(config.epcis().perPageDefault()).thenReturn(10);
    when(config.epcis().perPageMax()).thenReturn(100);
    when(config.epcis().pit().lazy()).thenReturn(true);
    when(config.epcis().pit().sweepInterval()).thenReturn("15s");

    final ContextAwareOpenSearchClient contextAware = mock(ContextAwareOpenSearchClient.class);
    when(contextAware.getAsyncClient()).thenReturn(async);
    when(contextAware.getAsyncClient(any())).thenReturn(async);
    final Map<String, String> tokens = new ConcurrentHashMap<>();
    final KeyValueRepository store = mock(KeyValueRepository.class);
    when(store.save(any())).thenAnswer(inv -> {
      final String token = UUID.randomUUID().toString();
      tokens.put(token, inv.getArgument(0));
      return Uni.createFrom().item(token);
    });
    when(store.getAndLease(any())).thenAnswer(inv -> Uni.createFrom().item(tokens.get(inv.<String>getArgument(0))));
    when(store.delete(any())).thenAnswer(inv -> Uni.createFrom().item(tokens.remove(inv.<String>getArgument(0))));
    final PitPaginationProvider paging = new PitPaginationProvider(config, store, contextAware, new SimpleMeterRegistry());

    final UserDetailsExtractor tenantOfTheCaller = mock(UserDetailsExtractor.class);
    when(tenantOfTheCaller.getDefaultGroup(any(Instance.class))).thenAnswer(inv -> caller.get());
    repository = new EventRepositoryImpl(config, null);
    repository.superUserAsyncClient = async;
    queries = new QueryRepositoryImpl(mapper, null, config, contextAware, paging, null, tenantOfTheCaller);
    queries.securityIdentity = mock(Instance.class);
  }

  @AfterAll
  static void stop() {
    if (opensearch != null) {
      opensearch.stop();
    }
  }

  @BeforeEach
  void sharedLayout() {
    when(config.capture().job().indexLayout()).thenReturn(CaptureJobIndexLayout.SHARED);
    caller.set(ACME);
  }

  private static boolean dockerAvailable() {
    try {
      return DockerClientFactory.instance().isDockerAvailable();
    } catch (RuntimeException e) {
      return false;
    }
  }

  private static String sharedIndex(final OffsetDateTime createdAt) {
    return CaptureJobIndexLayout.SHARED.indexName("capture-job", createdAt, null);
  }

  /** A capture of this tenant as the capture path stores it; answers the captureID. */
  private static String capture(final String tenant, final OffsetDateTime createdAt, final boolean running) {
    final String captureID = UUID.randomUUID().toString();
    final CaptureJobStatusMessage job = new CaptureJobStatusMessage(captureID, running, !running, createdAt, "rollback", running ? null : createdAt.plusSeconds(1), "bucket", "capture-document/" + captureID + ".json");
    final Map<String, Object> metadata = Map.of("capturedBy", Map.of("defaultGroup", tenant, "userID", tenant + "-user"));
    assertEquals(captureID, repository.saveCaptureJob(job, captureID, createdAt, tenant, metadata).await().atMost(WAIT));
    return captureID;
  }

  private static CaptureJob status(final String captureID) {
    return queries.getCaptureJobFromCaptureID(captureID).await().atMost(WAIT);
  }

  private static Set<String> listed() {
    final Set<String> ids = new java.util.HashSet<>();
    CaptureJobPageResult page = queries.getCaptureJobs(2).await().atMost(WAIT);
    while (true) {
      page.getCaptureJobs().forEach(job -> assertTrue(ids.add(job.getCaptureID()), "listed twice: " + job.getCaptureID()));
      if (page.getNextPageToken() == null) {
        return ids;
      }
      page = queries.getCaptureJobs(page.getNextPageToken(), Optional.of(2)).await().atMost(WAIT);
    }
  }

  private static Set<String> captureJobIndices() throws IOException {
    return client.cat().indices(c -> c.index("capture-job*")).valueBody().stream().map(r -> r.index()).collect(Collectors.toSet());
  }

  @Test
  @DisplayName("two tenants' jobs are written to the one index of the month, which has one primary shard")
  void written() throws IOException {
    final OffsetDateTime now = OffsetDateTime.now();
    final String ofAcme = capture(ACME, now, false);
    final String ofSandbox = capture(SANDBOX, now, false);

    final String index = sharedIndex(now);
    assertTrue(client.get(g -> g.index(index).id(ofAcme), Map.class).found());
    final Map<?, ?> stored = client.get(g -> g.index(index).id(ofSandbox), Map.class).source();
    assertNotNull(stored, "the sandbox's job is in the same index");
    assertEquals(SANDBOX, stored.get("defaultGroup"), "and carries its tenant");
    assertTrue(captureJobIndices().stream().noneMatch(name -> name.contains(ACME) || name.contains(SANDBOX)),
        "no index is named for a tenant: " + captureJobIndices());
    assertEquals(1, client.indices().getSettings(s -> s.index(index)).get(index).settings().index().numberOfShards());
    assertEquals("keyword",
        client.indices().getMapping(m -> m.index(index)).get(index).mappings().properties().get("defaultGroup")._kind().jsonValue());
  }

  @Test
  @DisplayName("the status of a job is read by its tenant and stays its tenant's after an update")
  void statusRead() throws IOException {
    final OffsetDateTime now = OffsetDateTime.now();
    final String captureID = capture(ACME, now, true);
    assertTrue(status(captureID).isRunning());

    final List<InvalidEPCISEventInfo> errors = new ArrayList<>(List.of(new InvalidEPCISEventInfo("InvalidEPCException", "Translation failed", 400, "no such EPC", List.of(1))));
    queries.updateCaptureBehaviour(captureID, false, false, errors, now.toZonedDateTime(), ACME);
    CaptureJob job = status(captureID);
    for (int i = 0; job.isRunning() && i < 50; i++) {
      job = Uni.createFrom().item(captureID).onItem().delayIt().by(Duration.ofMillis(100)).chain(queries::getCaptureJobFromCaptureID).await().atMost(WAIT);
    }
    assertFalse(job.isRunning(), "the update arrived");
    assertFalse(job.isSuccess());
    assertEquals(1, job.getErrors().size());
    final Map<?, ?> stored = client.get(g -> g.index(sharedIndex(now)).id(captureID), Map.class).source();
    assertEquals(ACME, stored.get("defaultGroup"), "the update left the tenant in place: " + stored);
    assertNotNull(stored.get("metadata"), "and the metadata document-level security reads: " + stored);
    assertEquals(captureID, stored.get("captureID"), "and everything else it did not change: " + stored);
    assertNotNull(stored.get("createdAt"));
  }

  @Test
  @DisplayName("a job older than last month is found by the search, for its tenant only")
  void olderJobsAreSearched() {
    final String old = capture(ACME, OffsetDateTime.now().minusMonths(4), false);
    assertEquals(old, status(old).getCaptureID());
    caller.set(SANDBOX);
    assertThrows(ResourceNotFoundException.class, () -> status(old));
  }

  @Test
  @DisplayName("tenant A sees neither the status of tenant B's job nor the job in its listing")
  void tenantsAreApart() {
    final OffsetDateTime now = OffsetDateTime.now();
    final String ofAcme = capture(ACME, now, false);
    final String ofSandbox = capture(SANDBOX, now, false);

    caller.set(SANDBOX);
    assertEquals(ofSandbox, status(ofSandbox).getCaptureID());
    assertThrows(ResourceNotFoundException.class, () -> status(ofAcme), "another tenant's captureID is no job of mine");
    final Set<String> sandboxSees = listed();
    assertTrue(sandboxSees.contains(ofSandbox));
    assertFalse(sandboxSees.contains(ofAcme), "the listing leaves out the other tenant");

    caller.set(ACME);
    final Set<String> acmeSees = listed();
    assertTrue(acmeSees.contains(ofAcme));
    assertFalse(acmeSees.contains(ofSandbox));
  }

  @Test
  @DisplayName("a caller without a tenant reads no capture jobs at all")
  void noTenantNoRead() {
    final String captureID = capture(ACME, OffsetDateTime.now(), false);
    for (final String none : new String[] {null, " "}) {
      caller.set(none);
      assertThrows(ForbiddenException.class, () -> status(captureID));
      assertThrows(ForbiddenException.class, () -> queries.getCaptureJobs(10).await().atMost(WAIT));
    }
  }

  @Test
  @DisplayName("the listing pages through the tenant's jobs of several months")
  void listing() {
    final String tenant = "lister";
    final Set<String> captured = new java.util.HashSet<>();
    for (int monthsAgo = 0; monthsAgo < 5; monthsAgo++) {
      captured.add(capture(tenant, OffsetDateTime.now().minusMonths(monthsAgo), false));
    }
    capture(ACME, OffsetDateTime.now(), false);
    caller.set(tenant);
    assertEquals(captured, listed());
  }

  @Test
  @DisplayName("jobs in the tenant's own indices of before are still read, by status and by listing")
  void legacyIndicesAreRead() throws IOException {
    when(config.capture().job().indexLayout()).thenReturn(CaptureJobIndexLayout.TENANT);
    final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
    final String tenant = "legacy";
    final String recent = capture(tenant, now, false);
    final String old = capture(tenant, now.minusMonths(3), false);
    assertTrue(captureJobIndices().contains("capture-job-legacy-" + now.toString().substring(0, 7)), captureJobIndices().toString());
    caller.set(tenant);
    assertEquals(recent, status(recent).getCaptureID(), "read by id in the tenant layout");

    // the switch to the shared layout: what was written before stays where it is
    when(config.capture().job().indexLayout()).thenReturn(CaptureJobIndexLayout.SHARED);
    final String after = capture(tenant, now, false);
    assertEquals(recent, status(recent).getCaptureID());
    assertEquals(old, status(old).getCaptureID());
    assertEquals(Set.of(recent, old, after), listed());
    caller.set(ACME);
    assertThrows(ResourceNotFoundException.class, () -> status(recent), "the old index is filtered like the new one");
    assertFalse(listed().contains(recent));
  }

  @Test
  @DisplayName("deleting one tenant's jobs by its capturedBy entry leaves the other tenants' jobs and the index")
  void tenantDeletion() throws IOException {
    final OffsetDateTime now = OffsetDateTime.now();
    final String tenant = "leaving";
    final String gone = capture(tenant, now, false);
    final String goneOld = capture(tenant, now.minusMonths(2), false);
    final String stays = capture(ACME, now, false);
    client.indices().refresh(r -> r.index("capture-job-*"));

    // the delete an account deletion runs (the resolver's TenantPurge): the exact tenant, on the
    // nested field document-level security reads, over every capture job index
    final long deleted = client.deleteByQuery(d -> d.index("capture-job-*").conflicts(Conflicts.Proceed).refresh(org.opensearch.client.opensearch._types.Refresh.True)
        .query(q -> q.nested(n -> n.path("metadata").query(nq -> nq.term(t -> t.field("metadata.capturedBy.defaultGroup").value(FieldValue.of(tenant))))))).deleted();
    assertEquals(2, deleted);

    caller.set(tenant);
    assertThrows(ResourceNotFoundException.class, () -> status(gone));
    assertThrows(ResourceNotFoundException.class, () -> status(goneOld));
    assertTrue(listed().isEmpty());
    caller.set(ACME);
    assertEquals(stays, status(stays).getCaptureID());
    assertTrue(client.indices().exists(e -> e.index(sharedIndex(now))).value());
    assertNull(client.get(g -> g.index(sharedIndex(now)).id(gone), Map.class).source());
  }
}
