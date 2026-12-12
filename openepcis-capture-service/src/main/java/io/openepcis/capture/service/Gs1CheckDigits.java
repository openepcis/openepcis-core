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
package io.openepcis.capture.service;

import com.fasterxml.jackson.databind.JsonNode;
import io.openepcis.identifiers.converter.util.ConverterUtil;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds a GS1 key with a wrong check digit in the Digital Links of an event.
 *
 * <p>The identifier converter takes a key apart without computing its check digit, so
 * https://id.gs1.org/01/49521230000139/21/X (check digit 8, not 9) was stored as a valid SGTIN. No
 * partner can match such a key to master data, and a resolver cannot answer for it, so EPCIS
 * capture refuses the event like any other invalid identifier. URNs carry no check digit and are
 * not affected; a URL whose segment after a key's AI does not have that key's form is left to the
 * other checks, so a date path such as /2024/01/15 is never mistaken for a GTIN.
 */
final class Gs1CheckDigits {

  /** Per AI: the length of the digits the check digit closes, and where they start in the value. */
  private record Key(String name, int start, int length, int minValueLength, int maxValueLength) {}

  private static final Map<String, Key> KEYS = Map.ofEntries(
      Map.entry("00", new Key("SSCC", 0, 18, 18, 18)),
      Map.entry("01", new Key("GTIN", 0, 14, 14, 14)),
      Map.entry("414", new Key("GLN", 0, 13, 13, 13)),
      Map.entry("417", new Key("PGLN", 0, 13, 13, 13)),
      Map.entry("8017", new Key("GSRN-P", 0, 18, 18, 18)),
      Map.entry("8018", new Key("GSRN", 0, 18, 18, 18)),
      Map.entry("402", new Key("GSIN", 0, 17, 17, 17)),
      Map.entry("253", new Key("GDTI", 0, 13, 13, 30)),
      Map.entry("255", new Key("GCN", 0, 13, 13, 25)),
      Map.entry("8003", new Key("GRAI", 1, 13, 14, 30)),
      Map.entry("8006", new Key("ITIP", 0, 14, 18, 18)));

  private static final Pattern KEY_IN_PATH =
      Pattern.compile("/(00|01|253|255|402|414|417|8003|8006|8017|8018)/([^/?#]+)");

  /** The fields of an event that hold a single identifier or a list of them. */
  private static final List<String> IDENTIFIER_FIELDS =
      List.of("epcList", "childEPCs", "parentID", "inputEPCList", "outputEPCList");

  private static final List<String> QUANTITY_LISTS =
      List.of("quantityList", "childQuantityList", "inputQuantityList", "outputQuantityList");

  private Gs1CheckDigits() {}

  /**
   * Why an identifier of the event has a wrong check digit, if one has. An error declaration is
   * left alone: it repeats an event captured before this check, whatever its identifiers, and
   * refusing it would leave that event impossible to declare erroneous.
   */
  static Optional<String> whyCheckDigitsFail(final JsonNode event) {
    if (event.hasNonNull("errorDeclaration")) {
      return Optional.empty();
    }
    final List<String[]> candidates = new ArrayList<>();
    for (final String field : IDENTIFIER_FIELDS) {
      values(event.path(field)).forEach(v -> candidates.add(new String[] {field, v}));
    }
    for (final String list : QUANTITY_LISTS) {
      for (final JsonNode element : iterable(event.path(list))) {
        candidates.add(new String[] {list + ".epcClass", element.path("epcClass").asText("")});
      }
    }
    candidates.add(new String[] {"readPoint.id", event.path("readPoint").path("id").asText("")});
    candidates.add(new String[] {"bizLocation.id", event.path("bizLocation").path("id").asText("")});
    for (final JsonNode source : iterable(event.path("sourceList"))) {
      candidates.add(new String[] {"sourceList.source", source.path("source").asText("")});
    }
    for (final JsonNode destination : iterable(event.path("destinationList"))) {
      candidates.add(new String[] {"destinationList.destination", destination.path("destination").asText("")});
    }
    for (final JsonNode transaction : iterable(event.path("bizTransactionList"))) {
      candidates.add(new String[] {"bizTransactionList.bizTransaction", transaction.path("bizTransaction").asText("")});
    }
    for (final JsonNode element : iterable(event.path("sensorElementList"))) {
      candidates.add(new String[] {"sensorMetadata.deviceID", element.path("sensorMetadata").path("deviceID").asText("")});
      for (final JsonNode report : iterable(element.path("sensorReport"))) {
        candidates.add(new String[] {"sensorReport.deviceID", report.path("deviceID").asText("")});
      }
    }
    for (final String[] candidate : candidates) {
      final Optional<String> wrong = wrongCheckDigit(candidate[1]);
      if (wrong.isPresent()) {
        return Optional.of(candidate[0] + " '" + candidate[1] + "' " + wrong.get());
      }
    }
    return Optional.empty();
  }

  /**
   * What is wrong with the check digit of a GS1 key in a Digital Link, if anything. Only a URI the
   * identifier converter takes for a GS1 Digital Link is judged: readPoint, bizLocation, sources,
   * destinations and transactions may hold any URL, and a private path such as
   * /logs/2026/01/20260112093045 merely looks like a key. Every key in the path is checked.
   */
  static Optional<String> wrongCheckDigit(final String uri) {
    if (uri == null || !(uri.startsWith("http://") || uri.startsWith("https://")) || !isGs1DigitalLink(uri)) {
      return Optional.empty();
    }
    final Matcher matcher = KEY_IN_PATH.matcher(uri);
    while (matcher.find()) {
      final Optional<String> wrong = wrongCheckDigit(KEYS.get(matcher.group(1)), matcher.group(2));
      if (wrong.isPresent()) {
        return wrong;
      }
    }
    return Optional.empty();
  }

  /** Whether the converter reads the URI as a GS1 Digital Link of an instance or a class. */
  private static boolean isGs1DigitalLink(final String uri) {
    try {
      ConverterUtil.toURN(uri);
      return true;
    } catch (RuntimeException instance) {
      try {
        ConverterUtil.toURNForClassLevelIdentifier(uri);
        return true;
      } catch (RuntimeException classLevel) {
        return false;
      }
    }
  }

  private static Optional<String> wrongCheckDigit(final Key key, final String value) {
    final int end = key.start() + key.length();
    if (value.length() < key.minValueLength() || value.length() > key.maxValueLength() || value.length() < end
        || !value.substring(0, end).chars().allMatch(Character::isDigit)) {
      return Optional.empty();
    }
    final String digits = value.substring(key.start(), end);
    final char expected = ConverterUtil.checksum(digits.substring(0, digits.length() - 1));
    final char actual = digits.charAt(digits.length() - 1);
    if (expected == actual) {
      return Optional.empty();
    }
    return Optional.of("has a wrong " + key.name() + " check digit: " + actual + " where the digits before it give " + expected);
  }

  private static List<String> values(final JsonNode node) {
    final List<String> values = new ArrayList<>();
    if (node.isTextual()) {
      values.add(node.asText());
    }
    for (final JsonNode value : iterable(node)) {
      values.add(value.asText(""));
    }
    return values;
  }

  private static Iterable<JsonNode> iterable(final JsonNode node) {
    return node.isArray() ? node : List.of();
  }
}
