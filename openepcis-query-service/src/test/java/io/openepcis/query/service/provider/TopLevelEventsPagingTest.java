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
package io.openepcis.query.service.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.openepcis.query.context.QueryContext;
import io.openepcis.query.service.util.QueryParamUtil;
import io.openepcis.query.service.validator.NamedQueryValidator;
import io.openepcis.query.util.UnitConverter;
import io.openepcis.repository.api.QueryRepository;
import io.openepcis.repository.config.RepositoryConfiguration;
import io.smallrye.mutiny.Uni;
import jakarta.enterprise.inject.Instance;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;

/**
 * Every top-level event list ({@code /eventTypes/{t}/events}, {@code /epcs/{epc}/events},
 * {@code /bizSteps/{s}/events}, ...) receives {@code perPage} as an argument. The request's own
 * copy of it must not reach the query parameters: there it is validated as a filter and refused
 * ("Invalid value type | perPage"). The real {@link QueryParamUtil} runs, so that validation does.
 */
class TopLevelEventsPagingTest {

  @SuppressWarnings("unchecked")
  private final QueryParamUtil queryParamUtil = spy(new QueryParamUtil(mock(UnitConverter.class), mock(Instance.class)));
  private final QueryRepository queryRepository = mock(QueryRepository.class);
  private final RepositoryConfiguration configuration = mock(RepositoryConfiguration.class, RETURNS_DEEP_STUBS);
  private final QueryServiceImpl service = new QueryServiceImpl(
      null, queryRepository, mock(NamedQueryValidator.class), null, null, null, queryParamUtil, configuration);

  static Stream<Arguments> endpoints() {
    return Stream.of(
        Arguments.of("eventTypes", (Function<Ctx, Uni<?>>) c -> c.service.getEventsByType("ObjectEvent", Optional.of(1), c.context), "eventType"),
        Arguments.of("epcs", (Function<Ctx, Uni<?>>) c -> c.service.getEventsByEPC("https://id.epc.is/01/09521234543213/21/1", Optional.of(1), c.context), "EPC"),
        Arguments.of("bizSteps", (Function<Ctx, Uni<?>>) c -> c.service.getTopLevelByFieldName("bizStep", "shipping", Optional.of(1), c.context), "EQ_bizStep"));
  }

  record Ctx(QueryServiceImpl service, QueryContext context) {}

  @ParameterizedTest(name = "{0}")
  @MethodSource("endpoints")
  void pagingIsNotAFilter(final String endpoint, final Function<Ctx, Uni<?>> call, final String filter) {
    final Map<String, Object> params = new HashMap<>();
    params.put("perPage", List.of("1"));
    params.put("nextPageToken", List.of(""));
    final QueryContext context = mock(QueryContext.class);
    when(context.getParams()).thenReturn(params);
    when(context.getGs1Extensions()).thenReturn(new AtomicReference<>(Optional.empty()));
    when(configuration.epcis().perPageDefault()).thenReturn(30);
    when(queryRepository.executeEventsQuery(any(), anyInt(), any(), anyBoolean(), any())).thenReturn(Uni.createFrom().nullItem());

    call.apply(new Ctx(service, context)).await().indefinitely();

    @SuppressWarnings("unchecked")
    final ArgumentCaptor<Map<String, Object>> passed = ArgumentCaptor.forClass(Map.class);
    verify(queryParamUtil).getListOfQueryParams(passed.capture(), eq(true), any());
    assertFalse(passed.getValue().containsKey("perPage"), endpoint + " passes perPage on as a filter");
    assertFalse(passed.getValue().containsKey("nextPageToken"), endpoint + " passes nextPageToken on as a filter");
    assertEquals(true, passed.getValue().containsKey(filter), endpoint + " lost its own filter");
    verify(queryRepository).executeEventsQuery(any(), eq(1), any(), eq(false), any());
  }
}
