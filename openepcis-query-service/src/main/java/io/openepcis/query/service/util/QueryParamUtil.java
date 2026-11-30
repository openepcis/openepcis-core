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
package io.openepcis.query.service.util;

import static io.openepcis.model.epcis.constants.QueryParameterConstants.CONTEXT;
import io.openepcis.query.data.QueryParam;
import io.openepcis.query.factory.QueryParamMapper;
import io.openepcis.query.util.UnitConverter;
import io.openepcis.repository.Constants;
import io.openepcis.service.api.ExtensionNamespaceRegistry;
import io.openepcis.service.common.ContextBuilder;
import io.smallrye.mutiny.Uni;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@ApplicationScoped
public class QueryParamUtil {
  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(QueryParamUtil.class);
  private final UnitConverter unitConverter;
  private final Instance<ExtensionNamespaceRegistry> registry;

  public Uni<List<QueryParam>> getListOfQueryParams(final Map<String, Object> params, Optional<String> gs1Extensions, String defaultGroup) {
    params.put(Constants.DEFAULT_GROUP, defaultGroup);
    return getListOfQueryParams(params, false, gs1Extensions);
  }

  public Uni<List<QueryParam>> getListOfQueryParams(Map<String, Object> params, boolean shouldAllowSingleValues, Optional<String> gs1Extensions) {
    return Uni.createFrom().emitter(emitter -> {
      try {
        final Optional<Map<String, Object>> declared = ContextBuilder.getGs1ExtensionAsMap(gs1Extensions);
        final QueryParamMapper mapper = new QueryParamMapper(shouldAllowSingleValues, unitConverter, params.get(CONTEXT), declared)
            .withRegisteredNamespaces(this::registeredNamespace);
        emitter.complete(params.entrySet().stream().filter(k -> !k.getKey().equals(CONTEXT)).map(mapper).collect(Collectors.toList()));
      } catch (RuntimeException e) {
        emitter.fail(e);
      }
    });
  }

  private Optional<String> registeredNamespace(final String prefix) {
    return registry.isResolvable() ? registry.get().namespaceOf(prefix) : Optional.empty();
  }

  @Inject
  public QueryParamUtil(UnitConverter unitConverter, Instance<ExtensionNamespaceRegistry> registry) {
    this.unitConverter = unitConverter;
    this.registry = registry;
  }

}
