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

import io.openepcis.repository.config.RepositoryConfiguration;
import io.openepcis.repository.util.EventIndexPeriod;
import io.quarkiverse.opensearch.OpenSearchClientName;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import java.util.Collection;
import java.util.List;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch.cat.indices.IndicesRecord;

/**
 * Refuses to start on a store whose event indices follow another period than the configured one
 * ({@code repository.epcis.event.index-period}).
 *
 * <p>A recapture is recognised by its create landing on the index and id of the stored event (see
 * {@link EventIndexPeriod}). If the period changed while events of the old one are still there, a
 * recaptured old event goes to the new index, is not recognised and is stored a second time,
 * without any error. Hence the check: the events are reindexed into the indices of the new period
 * first, and only then is the period changed.
 *
 * <p>Closed indices are left out: they take no writes and answer no search, so the indices of
 * the old period can stay, closed, as the fallback of a migration until it has proven itself.
 *
 * <p>A store that cannot be asked at startup is only logged: the repository then fails on its own
 * first call, with the store's own error.
 */
@ApplicationScoped
public class EventIndexLayoutCheck {

  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(EventIndexLayoutCheck.class);

  @Inject
  @OpenSearchClientName("admin")
  OpenSearchClient client;

  @Inject
  RepositoryConfiguration configuration;

  void onStart(@Observes final StartupEvent event) {
    final String prefix = configuration.epcis().event().index();
    final EventIndexPeriod period = configuration.epcis().event().indexPeriod();
    final List<String> indices;
    try {
      // a closed index takes no writes and answers no search, so it cannot hold a second copy
      // that anyone sees: the monthly indices of a migration stay closed as its fallback
      indices = client.cat().indices(c -> c.index(prefix + "-*")).valueBody().stream()
          .filter(record -> !"close".equals(record.status()))
          .map(IndicesRecord::index)
          .toList();
    } catch (Exception unreachable) {
      log.warn("could not list the event indices to check their period ({}): {}", period, unreachable.toString());
      return;
    }
    final List<String> other = otherPeriod(prefix, period, indices);
    if (!other.isEmpty()) {
      throw new IllegalStateException("repository.epcis.event.index-period is " + period.name().toLowerCase()
          + ", but these event indices follow another period: " + other + ". Recaptures of their events would"
          + " be stored a second time. Reindex them into the " + period.name().toLowerCase()
          + " indices and delete them, or set the period they follow.");
    }
    log.info("event indices follow the configured period ({}): {} found", period, indices.size());
  }

  /** The event indices of this prefix that are named for another period than this one. */
  static List<String> otherPeriod(final String prefix, final EventIndexPeriod period, final Collection<String> indices) {
    return indices.stream()
        .filter(index -> EventIndexPeriod.of(prefix, index).filter(p -> p != period).isPresent())
        .sorted()
        .toList();
  }
}
