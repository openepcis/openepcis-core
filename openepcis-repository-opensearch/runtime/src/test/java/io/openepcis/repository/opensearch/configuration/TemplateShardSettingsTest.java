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
package io.openepcis.repository.opensearch.configuration;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.opensearch.client.opensearch.indices.IndexSettings;

/** Shard and replica counts of the templates: the deployment's where it sets them, else the file's. */
class TemplateShardSettingsTest {

  private static JsonNode settingsOf(final String template) throws Exception {
    try (InputStream in = TemplateShardSettingsTest.class.getResourceAsStream("/templates/opensearch-indices/" + template)) {
      return new ObjectMapper().readTree(in).get("settings");
    }
  }

  @Test
  void templateValuesStandWhenTheDeploymentSetsNone() throws Exception {
    final JsonNode settings = settingsOf("capture-job-template.json");
    final IndexSettings index = OpenSearchInitializer.templateIndexSettings(settings, Optional.empty(), Optional.empty());
    assertEquals((Integer) settings.get("number_of_shards").asInt(), index.numberOfShards());
    assertEquals((Integer) settings.get("number_of_replicas").asInt(), index.numberOfReplicas());
  }

  @Test
  void deploymentShardCountReplacesTheTemplates() throws Exception {
    final IndexSettings index =
        OpenSearchInitializer.templateIndexSettings(settingsOf("capture-job-template.json"), Optional.of(1), Optional.empty());
    assertEquals(1, index.numberOfShards());
  }

  @Test
  void shardsAndReplicasAreIndependent() throws Exception {
    final JsonNode settings = settingsOf("epc-template.json");
    final IndexSettings index = OpenSearchInitializer.templateIndexSettings(settings, Optional.empty(), Optional.of(0));
    assertEquals((Integer) settings.get("number_of_shards").asInt(), index.numberOfShards());
    assertEquals(0, index.numberOfReplicas());
  }
}
