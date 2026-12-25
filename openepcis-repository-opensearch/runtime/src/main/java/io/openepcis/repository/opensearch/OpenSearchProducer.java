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

import com.fasterxml.jackson.databind.ObjectMapper;
import io.openepcis.repository.config.RepositoryConfiguration;
import io.openepcis.repository.opensearch.configuration.OpenSearchInitializer;
import io.quarkiverse.opensearch.OpenSearchClientName;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.opensearch.client.opensearch.OpenSearchClient;

@ApplicationScoped
public class OpenSearchProducer {

  @Inject ObjectMapper objectMapper;

  // Named "admin" client for index initialization (admin operations)
  @Inject
  @OpenSearchClientName("admin")
  OpenSearchClient superUserClient;

  @Inject OpenSearchConfig openSearchConfig;

  @Inject RepositoryConfiguration repositoryConfiguration;

  @Produces
  @Singleton
  public OpenSearchInitializer produceOpensearchInitializer() {
    return new OpenSearchInitializer(
        superUserClient,
        objectMapper,
        openSearchConfig,
        repositoryConfiguration.epcis().event().index(),
        repositoryConfiguration.epcis().event().indexPeriod());
  }
}
