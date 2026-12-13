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
package io.openepcis.query.factory;

import io.openepcis.query.builder.QueryBuilder;
import io.openepcis.query.data.QueryParam;
import io.openepcis.query.data.QueryParamName;
import io.openepcis.query.data.TypeQueryParam;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.lang3.StringUtils;

public class EqFilter extends AbstractFilter {

  final List<String> specificKeys =
      List.of(
          "bizTransactionList.type.asURI",
          "bizTransactionList.type.asURN",
          "bizTransactionList.type.asCaptured",
          "bizTransactionList.type.asBareString",
          "sourceList.type.asURN",
          "sourceList.type.asURI",
          "sourceList.type.asCaptured",
          "sourceList.type.asBareString",
          "destinationList.type.asURN",
          "destinationList.type.asURI",
          "destinationList.type.asCaptured",
          "destinationList.type.asBareString");

  public EqFilter(QueryParam key) {
    super(key, key.getValue());
  }

  public QueryBuilder getQuery() {
    if (getQueryParam() instanceof TypeQueryParam typeQueryParam) {
      return typedEntryQuery(typeQueryParam);
    }
    final QueryBuilder boolQuery = new QueryBuilder().addBoolQuery();
    final QueryParam queryParam = getQueryParam();
    final QueryParamName queryParamName = queryParam.getQueryParamName();

    queryParamName
        .getKeys()
        .forEach(
            (key, path) -> {
              QueryBuilder query;
              if (getValue() instanceof Collection) {
                query = new QueryBuilder().addTermsQuery(key, getValue());
              } else {
                query = new QueryBuilder().addTermQuery(key, getValue());
              }

              if (StringUtils.isBlank(path)) {
                boolQuery.addShouldClause(query);
              } else {
                QueryBuilder nestedQuery = new QueryBuilder().addNestedQuery(path, query);
                boolQuery.addShouldClause(nestedQuery);
              }
            });
    return boolQuery;
  }

  /**
   * EQ_source_type, EQ_destination_type and EQ_bizTransaction_type (EPCIS 2.0, 8.2.7.1): one entry
   * of the list must have the type from the parameter name and one of the values. Type and value
   * belong to the same entry, so both conditions sit inside one nested query. The type matches in
   * the notation it was given: bare word, URN, Web URI or a user-defined URI.
   */
  private QueryBuilder typedEntryQuery(final TypeQueryParam queryParam) {
    final Map<String, List<String>> typeKeysByPath = new LinkedHashMap<>();
    final Map<String, List<String>> valueKeysByPath = new LinkedHashMap<>();
    queryParam
        .getQueryParamName()
        .getKeys()
        .forEach(
            (key, path) ->
                (specificKeys.contains(key) ? typeKeysByPath : valueKeysByPath)
                    .computeIfAbsent(path, p -> new ArrayList<>())
                    .add(key));
    final Object values = getValue() instanceof Collection ? getValue() : List.of(getValue());
    final QueryBuilder anyEntry = new QueryBuilder().addBoolQuery();
    valueKeysByPath.forEach(
        (path, valueKeys) -> {
          final QueryBuilder type = new QueryBuilder().addBoolQuery();
          for (final String key : typeKeysByPath.getOrDefault(path, List.of())) {
            type.addShouldClause(new QueryBuilder().addTermsQuery(key, queryParam.getTypeValues()));
          }
          final QueryBuilder value = new QueryBuilder().addBoolQuery();
          for (final String key : valueKeys) {
            value.addShouldClause(new QueryBuilder().addTermsQuery(key, values));
          }
          final QueryBuilder entry =
              new QueryBuilder().addBoolQuery().addMustClause(type).addMustClause(value);
          anyEntry.addShouldClause(new QueryBuilder().addNestedQuery(path, entry));
        });
    return anyEntry;
  }
}
