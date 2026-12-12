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

import io.openepcis.digitallink.utils.Gs1UriEscape;
import io.openepcis.model.epcis.constants.CBVUrnPrefix;
import io.openepcis.model.epcis.constants.CommonConstants;
import io.openepcis.core.exception.UrnDLTransformationException;
import io.openepcis.core.exception.ValidationException;
import io.openepcis.constants.EPCIS;
import io.openepcis.identifiers.converter.StandardVocabConvertorUtil;
import io.openepcis.identifiers.converter.util.ConverterUtil;
import io.openepcis.model.epcis.Action;
import io.openepcis.model.epcis.exception.ExceptionMessages;
import io.openepcis.model.epcis.exception.QueryParameterException;
import io.openepcis.model.epcis.exception.QueryValidationException;
import io.openepcis.query.data.*;
import io.openepcis.query.util.DateUtility;
import io.openepcis.query.util.UnitConverter;
import org.apache.commons.lang3.tuple.ImmutablePair;
import org.apache.commons.lang3.tuple.Pair;
import java.text.ParseException;
import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

public class QueryParamMapper implements Function<Map.Entry<String, Object>, QueryParam> {
  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(QueryParamMapper.class);
  private static final String PIPE = "|";
  private static final String PIPE_REGEX = "\\|";
  private final UnitConverter unitConverter;
  private final boolean shouldAllowSingleValues;
  private Object context;
  private final Optional<Map<String, Object>> gs1Extensions;
  private Function<String, Optional<String>> registeredNamespaces = prefix -> Optional.empty();
  private final Set<QueryParamName> epcOrientedQueryParams = Set.of(QueryParamName.EPC, QueryParamName.EQ_readPoint, QueryParamName.EQ_bizLocation, QueryParamName.MATCH_epc, QueryParamName.MATCH_inputEPC, QueryParamName.MATCH_outputEPC, QueryParamName.MATCH_anyEPC, QueryParamName.EQ_deviceID, QueryParamName.MATCH_parentID);
  private final Set<QueryParamName> classLevelEpcOrientedQueryParams = Set.of(QueryParamName.EPC, QueryParamName.MATCH_epcClass, QueryParamName.MATCH_inputEPCClass, QueryParamName.MATCH_outputEPCClass, QueryParamName.MATCH_anyEPCClass);
  private final Set<QueryParamName> epcOrientedStandardVocabQueryParams = Set.of(QueryParamName.EQ_bizStep, QueryParamName.EQ_errorReason, QueryParamName.EQ_disposition, QueryParamName.EQ_persistentDisposition_set, QueryParamName.EQ_persistentDisposition_unset);
  private final Set<QueryParamName> dateTimeQueryParams = Set.of(QueryParamName.values()).stream().filter(n -> ValueType.DATE_TIME.equals(n.getValueType())).collect(Collectors.toSet());
  private final Set<QueryParamName> typeQueryParam = Set.of(QueryParamName.EQ_bizTransaction_type, QueryParamName.EQ_destination_type, QueryParamName.EQ_source_type);

  public QueryParamMapper(boolean shouldAllowSingleValues, UnitConverter unitConverter, Optional<Map<String, Object>> gs1Extensions) {
    this.shouldAllowSingleValues = shouldAllowSingleValues;
    this.unitConverter = unitConverter;
    this.gs1Extensions = gs1Extensions;
  }

  public QueryParamMapper(boolean shouldAllowSingleValues, UnitConverter unitConverter, Object context, Optional<Map<String, Object>> gs1Extesnions) {
    this.shouldAllowSingleValues = shouldAllowSingleValues;
    this.unitConverter = unitConverter;
    this.context = context;
    this.gs1Extensions = gs1Extesnions;
  }

  /**
   * Resolve a prefix that the request does not declare from the extensions the server has
   * registered (default prefix to namespace). Declarations in the request always win.
   */
  public QueryParamMapper withRegisteredNamespaces(final Function<String, Optional<String>> lookup) {
    this.registeredNamespaces = lookup == null ? prefix -> Optional.empty() : lookup;
    return this;
  }

  /**
   * The number a sensor-value filter compares against. A JSON body names it as a number
   * ({@code "GT_value_CEL": 25}), a URL or a list as text; both mean the same. The single value
   * used to go on as text, and the unit converter's cast to Number failed with a 500 when a named
   * query was saved.
   */
  static Double measuredValue(final String paramName, final Object value) {
    if (value instanceof Number number) {
      return number.doubleValue();
    }
    try {
      return Double.parseDouble(String.valueOf(value).trim());
    } catch (NumberFormatException e) {
      throw new QueryParameterException(paramName + " needs a number, got: " + value);
    }
  }

  /** A parameter that takes a list of alternatives (EPCIS 2.0 12.8.5), not one value to compare. */
  private static boolean isListParameter(final QueryParamName paramName) {
    return paramName.getValueType() == ValueType.STRING_LIST
        || paramName.getOperator() == OperatorType.EQ && (paramName.getValueType() == ValueType.PAIR || paramName.isUserExtension());
  }

  @Override
  public QueryParam apply(Map.Entry<String, Object> entry) {
    Object value = entry.getValue();
    final QueryParamName paramName = QueryParamName.parse(entry.getKey());
    // EPCIS 2.0 (12.8.5) separates the values of every list parameter with a pipe; MATCH_epc and
    // the other MATCH_ lists were split only for EQ_ and answered "Invalid value type" otherwise
    if (shouldAllowSingleValues && !(value instanceof Collection) && (paramName.getValueType() == ValueType.STRING_LIST || (paramName.getValueType() == ValueType.PAIR && paramName.getOperator() == OperatorType.EQ))) {
      if (value instanceof Boolean) {
        value = List.of((Boolean) value);
      } else {
        if (value.toString().contains(PIPE)) {
          value = List.of(value.toString().split(PIPE_REGEX));
        } else {
          value = List.of(value.toString());
        }
      }
    }
    // The same split for values that arrive as a list: the REST layer hands over typed
    // (EQ_bizTransaction_po), extension, ILMD, INNER and sensor parameters as one list per
    // query parameter, and "a|b" stayed one value there, which matched nothing
    if (shouldAllowSingleValues && value instanceof Collection<?> values && isListParameter(paramName)
        && values.stream().anyMatch(v -> v instanceof String text && text.contains(PIPE))) {
      value = values.stream()
          .flatMap(v -> v instanceof String text ? java.util.Arrays.stream(text.split(PIPE_REGEX)) : java.util.stream.Stream.of(v))
          .toList();
    }
    if (paramName.getValueType() == ValueType.PAIR && !paramName.isUserExtension()) {
      final Map<String, Number> uomValueMap = new HashMap<>();
      if (value instanceof Collection) {
        for (Object v : (List<Object>) value) {
          Pair<String, Object> uomValuePair = new ImmutablePair<>(entry.getKey().substring(entry.getKey().lastIndexOf("_") + 1), measuredValue(entry.getKey(), v));
          uomValueMap.putAll(unitConverter.multiConvertValueUOM(uomValuePair));
        }
      } else {
        Pair<String, Object> uomValuePair = new ImmutablePair<>(entry.getKey().substring(entry.getKey().lastIndexOf("_") + 1), measuredValue(entry.getKey(), value));
        uomValueMap.putAll(unitConverter.multiConvertValueUOM(uomValuePair));
      }
      value = uomValueMap;
    }
    if (paramName.isUserExtension()) {
      if (paramName.getQueryType().equals(EpcisQueryType.SIMPLE_EVENT_QUERY)) {
        final Object v = value;
        value = getFullyQualifiedPathOfCUIRE(paramName, entry.getKey()).stream().collect(Collectors.toMap(s -> s, s -> v));
      } else {
        value = Map.of(entry.getKey().substring(entry.getKey().lastIndexOf("_") + 1), value);
      }
    }
    if (paramName.isAppendURIPrefix()) {
      List<String> uriValue = new ArrayList<>();
      try {
        if (value instanceof Collection) {
          for (String val : (List<String>) value) {
            uriValue.add(appendURIPrefixToValue(val, paramName.getUriPrefix()));
          }
        }
      } catch (ClassCastException exception) {
        log.error(String.format(ExceptionMessages.VALUE_FOR_PARAM_NOT_AS_EXPECTED, paramName));
        throw new QueryParameterException(String.format(ExceptionMessages.VALUE_FOR_PARAM_NOT_AS_EXPECTED, paramName));
      }
      value = uriValue;
    }
    validate(paramName, value);
    if (epcOrientedQueryParams.contains(paramName) && value instanceof List<?> epcs) value = asIdentityWildcards((List<String>) epcs);
    if (epcOrientedQueryParams.contains(paramName)) value = withCanonicalDL((List<String>) value, gs1Extensions.isPresent() ? convertAsPerGs1Extension((List<String>) value) : convertToURN((List<String>) value), false);
    if (classLevelEpcOrientedQueryParams.contains(paramName)) value = withCanonicalDL((List<String>) value, gs1Extensions.isPresent() ? convertClassLevelEPCAsPerGs1Extension((List<String>) value) : convertClassLevelEPCToURN((List<String>) value), true);
    if (epcOrientedStandardVocabQueryParams.contains(paramName)) value = convertToURNForStandardVocab((List<String>) value);
    if (paramName == QueryParamName.EQ_type && value instanceof List<?> types) value = withGs1VocabularyForm((List<String>) types);
    if (dateTimeQueryParams.contains(paramName)) {
      if (value instanceof Collection<?>) {
        final Object o = ((Collection<?>) value).stream().toList().get(0);
        if (o instanceof String) {
          value = DateUtility.getInstance().parse(o.toString());
        } else if (o instanceof Date) {
          value = OffsetDateTime.from(((Date) o).toInstant());
        } else if (o instanceof OffsetDateTime) {
          value = o;
        }
      }
    }
    if (typeQueryParam.contains(paramName)) {
      return new TypeQueryParam(entry.getKey(), value, paramName.getUriPrefix(), entry.getKey());
    }
    return new QueryParam(entry.getKey(), value);
  }

  /**
   * The converted values plus the canonical Digital Link of every GS1 key among the originals.
   *
   * <p>An EPC URN carries the length of the company prefix, a Digital Link does not, and the
   * repository writes the URN of a captured Digital Link with the prefix length it looks up. A
   * query URN with another split of the same key, urn:epc:id:sgtin:952123.4000013.X against a
   * stored 9521230.400013.X, therefore matched nothing although EPCIS 2.0 (8.2.7.1.1) has both
   * name the same object. The canonical Digital Link is the same for every split and is stored
   * for every captured key, so the filters match it as well.
   */
  private static List<String> withCanonicalDL(final List<String> original, final List<String> converted, final boolean classLevel) {
    final java.util.LinkedHashSet<String> values = new LinkedHashSet<>(converted);
    for (final String epc : original) {
      canonicalDL(epc, classLevel).ifPresent(dl -> {
        values.add(dl);
        // events stored before the translator percent-encoded Digital Link values hold the
        // canonical link in its TDS form (/21/A!B); both forms are matched
        values.add(Gs1UriEscape.toUrnForm(dl));
      });
    }
    return List.copyOf(values);
  }

  private static Optional<String> canonicalDL(final String epc, final boolean classLevel) {
    if (epc == null || epc.contains("*") || !(epc.startsWith("urn:epc:") || epc.startsWith("http"))) {
      return Optional.empty();
    }
    try {
      // EPC is filtered as an instance and as a class: an instance URN must not yield the
      // Digital Link of its class (the converter cuts the serial off), nor a class URN an instance
      if (epc.startsWith("urn:")) {
        if (classLevel) {
          return epc.startsWith(CommonConstants.EPC_IDPAT_URN_PREFIX) || epc.startsWith(CommonConstants.EPC_CLASS_URN_PREFIX)
              ? Optional.ofNullable(ConverterUtil.toURIForClassLevelIdentifier(epc))
              : Optional.empty();
        }
        return epc.startsWith(CommonConstants.EPC_ID_URN_PREFIX) ? Optional.ofNullable(ConverterUtil.toURI(epc)) : Optional.empty();
      }
      if (classLevel) {
        return isInstanceDigitalLink(epc) ? Optional.empty() : Optional.ofNullable(ConverterUtil.toURNForClassLevelIdentifier(epc).get("canonicalDL"));
      }
      return Optional.ofNullable(ConverterUtil.toURN(epc).get("canonicalDL"));
    } catch (RuntimeException e) {
      // ValidationException included; not a GS1 key the converter knows (idpat, bic, a private URI): matched as given
      return Optional.empty();
    }
  }

  /** A Digital Link of one instance, which the instance converter takes. */
  private static boolean isInstanceDigitalLink(final String uri) {
    try {
      return ConverterUtil.toURN(uri) != null;
    } catch (RuntimeException e) {
      return false;
    }
  }

  /**
   * EPC pure identity patterns (EPCIS 2.0, 8.2.7.1.1; TDS urn:epc:idpat:) also as wildcards on the
   * stored instance URNs: urn:epc:idpat:sgtin:9521234.000001.* matches
   * urn:epc:id:sgtin:9521234.000001.X. The pattern itself stays, since a class in a quantity list
   * is stored in exactly that spelling.
   */
  private static List<String> asIdentityWildcards(final List<String> epcs) {
    final LinkedHashSet<String> values = new LinkedHashSet<>(epcs);
    for (final String epc : epcs) {
      if (epc != null && epc.startsWith(CommonConstants.EPC_IDPAT_URN_PREFIX)) {
        values.add(CommonConstants.EPC_ID_URN_PREFIX + epc.substring(CommonConstants.EPC_IDPAT_URN_PREFIX.length()));
      }
    }
    return List.copyOf(values);
  }

  /**
   * A sensor type given as a bare word, the spelling the EPCIS OpenAPI prescribes for standard
   * values (Temperature), together with its gs1: form. The repository resolves gs1:Temperature to
   * every stored spelling of the term, the bare word only to itself, so EQ_type=Temperature missed
   * events captured as gs1:Temperature or as a GS1 Web Vocabulary URI.
   */
  private static List<String> withGs1VocabularyForm(final List<String> types) {
    final LinkedHashSet<String> values = new LinkedHashSet<>(types);
    for (final String type : types) {
      if (type != null && !type.isBlank() && !type.contains(":")) {
        values.add(CBVUrnPrefix.SENSOR_TYPE + type.trim());
      }
    }
    return List.copyOf(values);
  }

  private List<String> convertAsPerGs1Extension(List<String> value) {
    try {
      return value.stream().map(epc -> gs1Extensions.get().containsKey(epc.split(":")[0]) || epc.startsWith("urn:") ? epc : convertEpcToURN(epc)).toList();
    } catch (UrnDLTransformationException exception) {
      throw new QueryValidationException("Custom value could not be resolved. GS1-Extensions contains invalid prefix", exception);
    }
  }

  private String convertEpcToURN(String epc) {
    final Map<String, String> map;
    try {
      map = ConverterUtil.toURN(epc);
    } catch (ValidationException e) {
      // Per EPCIS 2.0 §8.2.7.1.1, MATCH_anyEPC accepts any URI — URN, GS1
      // Digital Link, or wildcard pattern. If the DL→URN translator can't
      // canonicalise the value (unknown AI, wildcard, invalid check digit,
      // non-GS1 URI), fall back to matching the raw value literally against
      // the indexed form. Returning empty is acceptable; 400 is not.
      log.warn(String.format("epc %s could not be canonicalised to URN (%s) — matching literally", epc, e.getClass().getSimpleName()));
      return epc;
    }
    return map.get("asURN");
  }

  private List<String> convertClassLevelEPCAsPerGs1Extension(List<String> value) {
    try {
      return value.stream().map(epc -> (gs1Extensions.get().containsKey(epc.split(":")[0]) || epc.startsWith("urn:") || epc.startsWith("gs1:")) ? epc : convertToURNForClassLevelEPC(epc)).toList();
    } catch (UrnDLTransformationException exception) {
      throw new QueryValidationException("Custom value could not be resolved. GS1-Extensions contains invalid prefix", exception);
    }
  }

  private List<String> convertClassLevelEPCToURN(List<String> value) {
    return value.stream().map(epc -> {
      if (epc.startsWith("urn:") || epc.startsWith("gs1:")) {
        return epc;
      } else if (epc.startsWith("http")) {
        return convertToURNForClassLevelEPC(epc);
      } else {
        throw new QueryValidationException("Custom value could not be resolved. GS1-Extensions is missing");
      }
    }).toList();
  }

  private String convertToURNForClassLevelEPC(String epc) {
    final Map<String, String> map;
    try {
      map = ConverterUtil.toURNForClassLevelIdentifier(epc);
    } catch (ValidationException e) {
      // Same rationale as convertEpcToURN — fall back to literal match when
      // the value can't be canonicalised (wildcard, unknown AI, ...).
      log.warn(String.format("epc %s could not be canonicalised to URN class-level (%s) — matching literally", epc, e.getClass().getSimpleName()));
      return epc;
    }
    return map.get("asURN");
  }

  /**
   * A CBV value for a filter, in whichever of the three spellings the caller used.
   *
   * <p>EPCIS allows a standard vocabulary element as a URN, as a Web URI, or as
   * a bare string — {@code shipping} is as legal as
   * {@code https://ref.gs1.org/cbv/BizStep-shipping} — and the repository stores
   * all three forms next to each other ({@code asURN}, {@code asURI},
   * {@code asCaptured}) precisely so that any of them can be asked for.
   *
   * <p>The converter, however, only understands the Web-URI form. Most of these
   * filters never notice, because their {@link QueryParamName} carries a URN
   * prefix and a bare value is prefixed before it gets here —
   * {@code EQ_bizStep=shipping} becomes
   * {@code urn:epcglobal:cbv:bizstep:shipping} on the way. {@code EQ_errorReason}
   * carries no prefix, so a bare value reached the converter, failed, and came
   * back to the caller as a <b>500</b>. Measured against a running repository on
   * 2026-08-29: {@code EQ_errorReason=did_not_occur} answered "a server-side
   * error occurred", while the same query in the URN spelling answered 200.
   *
   * <p>So a value the converter cannot place is now left exactly as it came. It
   * is not an error: it matches the {@code asCaptured} key, which is where a
   * bare value is stored. Only the Web-URI form is translated, because that is
   * the one form the index does not keep verbatim.
   */
  private List<String> convertToURNForStandardVocab(List<String> value) {
    return value.stream().map(epc -> (epc.startsWith("urn:") || epc.startsWith("gs1:")) ? epc : convertStandardVocabToURN(epc)).toList();
  }

  private String convertStandardVocabToURN(String epc) {
    try {
      return StandardVocabConvertorUtil.toURN(epc);
    } catch (ValidationException e) {
      // Not a Web URI of a standard vocabulary element — a bare CBV value, or
      // something this build does not know. Either way the caller's own
      // spelling is the better guess than a failed request: an unknown value
      // simply matches nothing, which is an answer.
      log.debug("Standard vocabulary value '{}' left as it came: {}", epc, e.getMessage());
      return epc;
    }
  }

  private List<String> convertToURN(List<String> value) {
    return value.stream().map(epc -> {
      if (epc.startsWith("urn:")) {
        return epc;
      } else if (epc.startsWith("http")) {
        return convertEpcToURN(epc);
      } else {
        throw new QueryValidationException("Custom value could not be resolved. GS1-Extensions is missing");
      }
    }).toList();
  }

  /**
   * The stored paths an extension-field parameter matches, built the way capture stores them.
   *
   * <p>The parameter names the field as CURIEs, {@code EQ_benetag:uid}, or as a dotted path of
   * CURIEs, {@code EQ_ex:a.ex:b}, for a field nested in a top-level extension. Each prefix is
   * expanded on its own (see {@link #namespaceOf}). Where the parameter matches on a stored
   * {@code path} (the top-level families EQ_/GT_/GE_/LT_/LE_/EXISTS_fieldname and their ILMD,
   * readPoint and bizLocation counterparts), the result is that path verbatim: capture writes a
   * top-level event extension as {@code ".<iri>"}, a field nested in one as
   * {@code "<iriA>.<iriB>"}, and inside an area as {@code "ilmd.<iri>"} or
   * {@code "ilmd.<iriA>.<iriB>"}. The families that match on {@code expandedKey} get the
   * expanded name of the field.
   */
  private List<String> getFullyQualifiedPathOfCUIRE(final QueryParamName paramName, final String paramKey) {
    final String curies = paramKey.substring(paramName.name().lastIndexOf('_') + 1);
    final List<String> iris = new ArrayList<>();
    for (final String curie : curies.split("\\.")) {
      final int colon = curie.indexOf(':');
      if (colon <= 0 || colon == curie.length() - 1) {
        throw new QueryParameterException(String.format("%s: '%s' is not a prefixed field name (prefix:name)", paramKey, curie));
      }
      iris.add(expand(namespaceOf(curie.substring(0, colon), paramKey), curie.substring(colon + 1)));
    }
    final Optional<String> area = storedPathArea(paramName);
    if (area.isPresent()) {
      final String joined = String.join(".", iris);
      if (area.get().isEmpty()) {
        return List.of(iris.size() == 1 ? "." + joined : joined);
      }
      return List.of(area.get() + joined);
    }
    if (iris.size() >= 2) {
      return List.of(iris.get(iris.size() - 1), String.join(".", iris));
    }
    return List.of(iris.get(0));
  }

  /**
   * The area in front of a stored path ({@code ""}, {@code "ilmd."}, {@code "readPoint."}, ...)
   * when the parameter matches on a stored {@code path}; empty when it matches on
   * {@code expandedKey}.
   */
  static Optional<String> storedPathArea(final QueryParamName paramName) {
    if (paramName.getKeys() == null) {
      return Optional.empty();
    }
    for (final String key : paramName.getKeys().keySet()) {
      for (final String suffix : List.of("innerUserExtensions.path", "userExtensions.path")) {
        if (key.endsWith(suffix)) {
          return Optional.of(key.substring(0, key.length() - suffix.length()));
        }
      }
    }
    return Optional.empty();
  }

  /** Namespace and local name joined as capture joins them (EventConvertor.getExpandedKeyForUserExtension). */
  private static String expand(final String namespace, final String localName) {
    return namespace.endsWith("/") ? namespace + localName : namespace + "/" + localName;
  }

  /**
   * The namespace of a prefix used in an extension-field parameter.
   *
   * <p>EPCIS 2.0 (section 12.8, query body syntax) lets the client declare it in the
   * {@code GS1-Extensions} header or in {@code @context}; those come first, the header over
   * {@code @context}. Then the prefixes of the standard EPCIS context. Last the extensions this
   * server has registered, by their default prefix, so a query on a registered extension works
   * without a declaration; a declaration always wins over the registry. A prefix found nowhere is
   * the client's mistake and answered as a QueryParameterException (400), never a 500.
   */
  String namespaceOf(final String prefix, final String paramKey) {
    final Object declared = declaredNamespaces().get(prefix);
    if (declared instanceof String ns && !ns.isBlank()) {
      return ns.trim();
    }
    final Object standard = EPCIS.EPCIS_DEFAULT_NAMESPACES.get(prefix);
    if (standard != null && !standard.toString().isBlank()) {
      return standard.toString();
    }
    return registeredNamespaces
        .apply(prefix)
        .filter(ns -> !ns.isBlank())
        .orElseThrow(() -> {
          log.info("{}: prefix '{}' declared neither in GS1-Extensions nor @context nor registered", paramKey, prefix);
          return new QueryParameterException(String.format(
              "%s: the prefix '%s' is not declared. Declare it in the GS1-Extensions header (%s=<namespace>) or in @context.",
              paramKey, prefix, prefix));
        });
  }

  /** Prefix to namespace as the request declares them: {@code @context} first, the header over it. */
  private Map<String, Object> declaredNamespaces() {
    final Map<String, Object> declared = new HashMap<>();
    if (context instanceof Map<?, ?> map) {
      map.forEach((k, v) -> declared.put(String.valueOf(k), v));
    } else if (context instanceof Collection<?> list) {
      // a JSON-LD @context may mix the standard context URL (a string) with prefix maps
      list.stream().filter(Map.class::isInstance).map(m -> (Map<?, ?>) m)
          .forEach(m -> m.forEach((k, v) -> declared.put(String.valueOf(k), v)));
    }
    gs1Extensions.ifPresent(declared::putAll);
    return declared;
  }

  static boolean isVoidExists(QueryParamName paramName) {
    return paramName.getOperator() == OperatorType.EXISTS && paramName.getValueType() != ValueType.PAIR;
  }

  public void validate(QueryParamName paramName, Object value) throws QueryParameterException {
    validateQueryParamName(paramName, value);
    validateActionValue(paramName, value);
    validateOrderByField(paramName, value);
  }

  private void validateOrderByField(QueryParamName paramName, Object value) {
    if (QueryParamName.orderBy.equals(paramName)) {
      try {
        EpcisEventValidSortableFields.valueOf(String.valueOf(value));
      } catch (ClassCastException e) {
        throw new QueryParameterException(String.format(ExceptionMessages.INVALID_VALUE, QueryParamName.orderBy, value));
      } catch (IllegalArgumentException e) {
        if (!String.valueOf(value).contains(":")) {
          throw new QueryParameterException(String.format(ExceptionMessages.INVALID_VALUE, QueryParamName.orderBy, value));
        }
      }
    }
  }

  private void validateQueryParamName(QueryParamName paramName, Object value) {
    if (isVoidExists(paramName)) {
      // EPCIS 2.0 8.2.7.1 types EXISTS_errorDeclaration and its kind as Void: the value is
      // ignored. The GS1 OpenAPI sends true or false. Both used to fail here as "not a number".
      return;
    }
    QueryParameterException queryexp = new QueryParameterException(String.format(ExceptionMessages.INVALID_VALUE_TYPE, paramName.toString()));
    try {
      if (!paramName.validate(value)) {
        throw queryexp;
      }
    } catch (ClassCastException e) {
      throw queryexp;
    } catch (ParseException e) {
      throw new QueryParameterException(String.format(ExceptionMessages.INVALID_VALUE, paramName, value));
    } catch (DateTimeException e) {
      // A timestamp the client cannot spell is the client's mistake, not ours.
      // OffsetDateTime.parse throws DateTimeParseException, which is unchecked and
      // therefore used to travel past every catch here into the generic mapper,
      // where it became a 500. It also has to name the parameter: the parse error
      // alone quotes the text and leaves the caller guessing which one it was.
      throw new QueryParameterException(String.format(ExceptionMessages.INVALID_VALUE, paramName, value));
    }
  }

  @SuppressWarnings("unchecked")
  private void validateActionValue(QueryParamName paramName, Object value) {
    if (QueryParamName.EQ_action.equals(paramName)) {
      try {
        if (value instanceof Collection) {
          ((Collection<String>) value).forEach(Action::valueOf);
        } else {
          Action.valueOf(value.toString());
        }
      } catch (ClassCastException | IllegalArgumentException e) {
        throw new QueryParameterException(ExceptionMessages.VALID_ACTION_VALUES);
      }
    }
  }

  private String appendURIPrefixToValue(String value, String uriPrefix) {
    String prefix = value.substring(0, value.lastIndexOf(":") + 1);
    String payload = value.substring(value.lastIndexOf(":") + 1);
    if (prefix.isBlank()) value = uriPrefix.concat(payload);
    return value;
  }
}
