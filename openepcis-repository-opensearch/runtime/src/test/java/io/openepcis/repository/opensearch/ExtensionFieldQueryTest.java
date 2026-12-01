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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.openepcis.model.epcis.ObjectEvent;
import io.openepcis.model.epcis.UserExtensionField;
import io.openepcis.query.data.QueryParam;
import io.openepcis.query.factory.FilterFactory;
import io.openepcis.query.factory.QueryFactory;
import io.openepcis.query.factory.QueryParamMapper;
import io.openepcis.repository.opensearch.util.QueryConverterOpenSearchJC;
import io.openepcis.repository.util.EventConvertor;
import io.openepcis.service.util.UserExtensionExtractor;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.hc.core5.http.HttpHost;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.opensearch.client.json.jackson.JacksonJsonpMapper;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.Refresh;
import org.opensearch.client.opensearch.core.IndexRequest;
import org.opensearch.client.opensearch.core.SearchResponse;
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/**
 * Extension-field queries end to end: the events are stored the way capture extracts and
 * converts their extension fields (UserExtensionExtractor, EventConvertor), the parameters go
 * through QueryParamMapper and QueryFactory the way GET /events sends them, against the index
 * template the repository installs.
 *
 * <p>Before: {@code EQ_benetag:uid=<uid>} found nothing (it looked among nested fields only),
 * while {@code EXISTS_benetag:uid} worked; ILMD and nested paths with mixed prefixes did not
 * match what capture stored.
 */
class ExtensionFieldQueryTest {

  private static final DockerImageName IMAGE =
      DockerImageName.parse("opensearchproject/opensearch:2.18.0");
  private static final String INDEX = "epcis-event-minecraft-2026-11";
  private static final String BENETAG = "https://ref.openepcis.org/extensions/product/benetag/";
  private static final Map<String, Object> CONTEXT =
      Map.of("benetag", BENETAG, "ex", "https://example.com/a/", "ey", "https://example.org/b");
  private static final String UID = "04DE5F1EACC040";
  private static final ObjectMapper JSON = new ObjectMapper();

  private static GenericContainer<?> opensearch;
  private static OpenSearchClient client;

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
    client =
        new OpenSearchClient(
            ApacheHttpClient5TransportBuilder.builder(
                    new HttpHost("http", opensearch.getHost(), opensearch.getMappedPort(9200)))
                .setMapper(new JacksonJsonpMapper())
                .build());

    final String mappings;
    try (InputStream in =
        ExtensionFieldQueryTest.class.getResourceAsStream(
            "/templates/opensearch-indices/epcis-event-template.json")) {
      mappings = JSON.writeValueAsString(JSON.readTree(in).get("mappings"));
    }
    client.indices().create(c -> c.index(INDEX).mappings(m -> m.withJson(new StringReader(mappings))));

    index("""
        {"type": "ObjectEvent", "benetag:uid": "%s", "benetag:counter": 7,
         "ex:outer": {"ey:inner": "deep", "ex:n": 3},
         "ilmd": {"ex:lot": "L1"}}""".formatted(UID));
    index("""
        {"type": "ObjectEvent", "benetag:uid": "04AAAAAAAAAAAA", "benetag:counter": 2}""");
    index("""
        {"type": "ObjectEvent"}""");
  }

  /** An event as capture stores its extension fields (EPCISEventPersistenceService.setUserExtensionsForAll). */
  private static void index(final String event) throws IOException {
    final ObjectNode json = (ObjectNode) JSON.readTree(event);
    final Set<UserExtensionField> fields = new HashSet<>();
    final ObjectEvent captured = new ObjectEvent();
    final Map<String, Object> userExtensions = UserExtensionExtractor.getUserExtensions(json, "", CONTEXT, fields);
    captured.setUserExtensions(userExtensions);
    captured.setInnerUserExtensions(
        UserExtensionExtractor.getInnerUserExtensions(userExtensions, json, new HashMap<>(), "", CONTEXT, fields));
    if (json.has("ilmd")) {
      UserExtensionExtractor.extractUserExtensionFromIlmd(json, captured, CONTEXT, fields);
    }
    final List<Object> context = List.of(CONTEXT);
    final Map<String, Object> document = new HashMap<>();
    document.put("type", "ObjectEvent");
    document.put("metadata", List.of(Map.of("visible", true, "capturedBy", Map.of("defaultGroup", "minecraft"))));
    putIfAny(document, "userExtensions", EventConvertor.getUserExtensionsFromCoreModel(context, captured.getUserExtensions()));
    putIfAny(document, "innerUserExtensions", EventConvertor.getUserExtensionsFromCoreModel(context, captured.getInnerUserExtensions()));
    if (captured.getIlmd() != null) {
      final Map<String, Object> ilmd = new HashMap<>();
      putIfAny(ilmd, "userExtensions", EventConvertor.getUserExtensionsFromCoreModel(context, captured.getIlmd().getUserExtensions()));
      putIfAny(ilmd, "innerUserExtensions", EventConvertor.getUserExtensionsFromCoreModel(context, captured.getIlmd().getInnerUserExtensions()));
      document.put("ilmd", ilmd);
    }
    client.index(
        new IndexRequest.Builder<Map<String, Object>>()
            .index(INDEX)
            .document(document)
            .refresh(Refresh.True)
            .build());
  }

  private static void putIfAny(final Map<String, Object> document, final String key, final Object value) {
    if (value != null) {
      document.put(key, value);
    }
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

  /** One parameter with the prefixes declared as the GS1-Extensions header declares them. */
  @SuppressWarnings("rawtypes")
  private static long hits(final String name, final Object value) throws IOException {
    final QueryParam param =
        new QueryParamMapper(true, null, Optional.of(new HashMap<>(CONTEXT))).apply(Map.entry(name, value));
    final QueryFactory factory = new QueryFactory(new FilterFactory());
    final SearchResponse<Map> response =
        client.search(
            s -> s.index(INDEX).query(QueryConverterOpenSearchJC.convert(factory.createMainQuery(List.of(param)).build())),
            Map.class);
    assertEquals(0, response.shards().failed(), "shards failed: " + response.shards().failures());
    return response.hits().total().value();
  }

  @Test
  @DisplayName("EQ_ on a top-level extension field finds the event with that value")
  void eqTopLevel() throws IOException {
    assertEquals(1, hits("EQ_benetag:uid", UID));
    assertEquals(2, hits("EQ_benetag:uid", UID + "|04AAAAAAAAAAAA"), "a list of values is OR-ed");
    assertEquals(0, hits("EQ_benetag:uid", "04FFFFFFFFFFFF"));
  }

  @Test
  @DisplayName("EXISTS_ on a top-level extension field finds every event that has it")
  void existsTopLevel() throws IOException {
    assertEquals(2, hits("EXISTS_benetag:uid", "true"));
    assertEquals(1, hits("EXISTS_ex:outer", "true"));
  }

  @Test
  @DisplayName("GT_ and LT_ compare a numeric top-level extension field")
  void rangeTopLevel() throws IOException {
    assertEquals(1, hits("GT_benetag:counter", "5"));
    assertEquals(1, hits("LT_benetag:counter", "5"));
    assertEquals(2, hits("GE_benetag:counter", "2"));
  }

  @Test
  @DisplayName("a field nested in a top-level extension, prefixes mixed, by its dotted path")
  void nestedPath() throws IOException {
    assertEquals(1, hits("EQ_ex:outer.ey:inner", "deep"));
    assertEquals(1, hits("EXISTS_ex:outer.ey:inner", "true"));
    assertEquals(1, hits("GT_ex:outer.ex:n", "2"));
    assertEquals(1, hits("EQ_INNER_ey:inner", "deep"), "EQ_INNER_ is unchanged");
  }

  @Test
  @DisplayName("an ILMD extension field")
  void ilmd() throws IOException {
    assertEquals(1, hits("EQ_ILMD_ex:lot", "L1"));
    assertEquals(1, hits("EXISTS_ILMD_ex:lot", "true"));
    assertEquals(0, hits("EQ_ILMD_ex:lot", "L2"));
  }
}
