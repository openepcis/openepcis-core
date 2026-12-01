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
package io.openepcis.query.tests.factory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.openepcis.model.epcis.exception.QueryParameterException;
import io.openepcis.query.data.QueryParam;
import io.openepcis.query.data.QueryParamName;
import io.openepcis.query.factory.QueryParamMapper;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Extension-field parameters ({@code EQ_benetag:uid}, {@code EXISTS_benetag:uid}, ...) name the
 * field by prefix; the mapper turns that into the path capture stored. Measured on epc.is on
 * 2026-11-30: {@code EXISTS_mc:player} found events while {@code EQ_mc:player=<the same value>}
 * found none, because EQ_ looked among the nested fields only; and a prefix missing from a
 * GS1-Extensions header that named another one answered 500 (NullPointerException) instead of 400.
 */
class ExtensionFieldQueryParamTest {

  private static final String BENETAG = "https://ref.openepcis.org/extensions/product/benetag/";
  private static final String EX = "https://example.com/a/";
  private static final String EY = "https://example.org/b";

  private static Optional<Map<String, Object>> header(final Object... pairs) {
    final Map<String, Object> map = new HashMap<>();
    for (int i = 0; i < pairs.length; i += 2) {
      map.put((String) pairs[i], pairs[i + 1]);
    }
    return Optional.of(map);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> paths(final QueryParamMapper mapper, final String name, final Object value) {
    return (Map<String, Object>) mapper.apply(Map.entry(name, value)).getValue();
  }

  private static QueryParamMapper declaring(final Object... pairs) {
    return new QueryParamMapper(true, null, header(pairs));
  }

  @Test
  @DisplayName("a top-level field is matched on its stored path, with the leading dot")
  void topLevelField() {
    final QueryParamMapper mapper = declaring("benetag", BENETAG);
    assertEquals(Map.of("." + BENETAG + "uid", List.of("04DE5F1EACC040")), paths(mapper, "EQ_benetag:uid", "04DE5F1EACC040"));
    assertEquals(Map.of("." + BENETAG + "uid", "true"), paths(mapper, "EXISTS_benetag:uid", "true"));
    assertEquals(Map.of("." + BENETAG + "counter", "5"), paths(mapper, "GT_benetag:counter", "5"));
  }

  @Test
  @DisplayName("EQ_ and the range operators look in the top-level and the nested extensions")
  void topLevelFamilyCoversBothAreas() {
    for (final QueryParamName name : List.of(QueryParamName.EQ_fieldname, QueryParamName.GT_fieldname,
        QueryParamName.GE_fieldname, QueryParamName.LT_fieldname, QueryParamName.LE_fieldname, QueryParamName.EXISTS_fieldname)) {
      assertEquals(
          Map.of("userExtensions.path", "userExtensions.", "innerUserExtensions.path", "innerUserExtensions."),
          name.getKeys(), name.name());
    }
  }

  @Test
  @DisplayName("a nested path expands every segment with its own prefix and has no leading dot")
  void nestedPathWithMixedPrefixes() {
    final QueryParamMapper mapper = declaring("ex", EX, "ey", EY);
    assertEquals(Map.of(EX + "outer." + EY + "/inner", List.of("deep")), paths(mapper, "EQ_ex:outer.ey:inner", "deep"));
  }

  @Test
  @DisplayName("an ILMD field is matched on ilmd.<iri>, as capture stores it")
  void ilmdField() {
    final QueryParamMapper mapper = declaring("ex", EX);
    assertEquals(Map.of("ilmd." + EX + "lot", List.of("L1")), paths(mapper, "EQ_ILMD_ex:lot", "L1"));
    assertEquals(Map.of("ilmd." + EX + "lot", "true"), paths(mapper, "EXISTS_ILMD_ex:lot", "true"));
  }

  @Test
  @DisplayName("INNER_ still matches the expanded name of the field")
  void innerUnchanged() {
    assertEquals(Map.of(EX + "inner", List.of("deep")), paths(declaring("ex", EX), "EQ_INNER_ex:inner", "deep"));
  }

  @Test
  @DisplayName("local names may carry digits and underscores, as the EPCIS 2.0.1 query schema allows")
  void localNameAsInTheQuerySchema() {
    assertEquals(QueryParamName.EQ_fieldname, QueryParamName.parse("EQ_benetag:sdm_file2"));
    assertEquals(QueryParamName.EXISTS_fieldname, QueryParamName.parse("EXISTS_benetag:sdmFileReadKey"));
  }

  @Test
  @DisplayName("a prefix the request does not declare is a 400, also when the header declares another one")
  void undeclaredPrefixIsTheClientsMistake() {
    final QueryParameterException withOtherHeader =
        assertThrows(QueryParameterException.class, () -> paths(declaring("mc", "https://openepcis.io/factory/mc"), "EXISTS_benetag:uid", "true"));
    assertTrue(withOtherHeader.getMessage().contains("benetag"), withOtherHeader.getMessage());
    assertThrows(QueryParameterException.class, () -> paths(new QueryParamMapper(true, null, Optional.empty()), "EQ_benetag:uid", "x"));
  }

  @Test
  @DisplayName("the standard prefixes need no declaration, with or without a header")
  void standardPrefixes() {
    assertEquals(Map.of("ilmd.https://ref.gs1.org/voc/expirationDate", "true"),
        paths(declaring("mc", "https://openepcis.io/factory/mc"), "EXISTS_ILMD_gs1:expirationDate", "true"));
  }

  @Test
  @DisplayName("a registered extension resolves without a declaration; a declaration wins")
  void registryFallback() {
    final QueryParamMapper registered = new QueryParamMapper(true, null, Optional.empty())
        .withRegisteredNamespaces(prefix -> "benetag".equals(prefix) ? Optional.of(BENETAG) : Optional.empty());
    assertEquals(Map.of("." + BENETAG + "uid", "true"), paths(registered, "EXISTS_benetag:uid", "true"));

    final QueryParamMapper declared = declaring("benetag", "https://example.com/other/")
        .withRegisteredNamespaces(prefix -> Optional.of(BENETAG));
    assertEquals(Map.of(".https://example.com/other/uid", "true"), paths(declared, "EXISTS_benetag:uid", "true"));
  }

  @Test
  @DisplayName("@context of a query body declares prefixes too, next to the standard context URL")
  void contextOfAQueryBody() {
    final QueryParamMapper mapper = new QueryParamMapper(true, null,
        List.of("https://ref.gs1.org/standards/epcis/epcis-context.jsonld", Map.of("benetag", BENETAG)), Optional.empty());
    assertEquals(Map.of("." + BENETAG + "uid", "true"), paths(mapper, "EXISTS_benetag:uid", "true"));
  }

  @Test
  @DisplayName("the mapper output is what the parameter carries")
  void queryParamCarriesIt() {
    final QueryParam param = declaring("benetag", BENETAG).apply(Map.entry("EQ_benetag:uid", "a|b"));
    assertEquals(QueryParamName.EQ_fieldname, param.getQueryParamName());
    assertEquals(Map.of("." + BENETAG + "uid", List.of("a", "b")), param.getValue());
  }
}
