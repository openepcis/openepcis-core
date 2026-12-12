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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class Gs1CheckDigitsTest {

  @Test
  void wrongGtinCheckDigitIsFound() {
    assertTrue(Gs1CheckDigits.wrongCheckDigit("https://id.gs1.org/01/49521230000139/21/X").isPresent());
    assertFalse(Gs1CheckDigits.wrongCheckDigit("https://id.gs1.org/01/49521230000138/21/X").isPresent());
  }

  @Test
  void otherKeysAndNonKeys() {
    assertFalse(Gs1CheckDigits.wrongCheckDigit("urn:epc:id:sgtin:952123.4000013.X").isPresent());
    assertFalse(Gs1CheckDigits.wrongCheckDigit("https://example.com/2024/01/15").isPresent());
    assertTrue(Gs1CheckDigits.wrongCheckDigit("https://id.gs1.org/414/9521234000001").isPresent());
    assertFalse(Gs1CheckDigits.wrongCheckDigit("https://id.gs1.org/414/9521234000006").isPresent());
    assertFalse(Gs1CheckDigits.wrongCheckDigit("https://id.gs1.org/00/095212340000000013").isPresent());
  }

  @Test
  void eventFieldsAreScanned() throws Exception {
    final var event = new ObjectMapper().readTree(
        "{\"epcList\":[\"https://id.gs1.org/01/49521230000138/21/A\"],"
            + "\"bizLocation\":{\"id\":\"https://id.gs1.org/414/9521234000006\"},"
            + "\"quantityList\":[{\"epcClass\":\"https://id.gs1.org/01/49521230000139/10/L\"}]}");
    assertTrue(Gs1CheckDigits.whyCheckDigitsFail(event).orElse("").startsWith("quantityList.epcClass"));
  }

  @Test
  void privatePathsThatLookLikeKeysAreNotJudged() {
    assertFalse(Gs1CheckDigits.wrongCheckDigit("https://example.com/logs/2026/01/20260112093045").isPresent());
  }

  @Test
  void aKeyBehindAPathPrefixIsJudged() {
    assertTrue(Gs1CheckDigits.wrongCheckDigit("https://x.example/shop/414/9521234000001").isPresent());
  }

  @Test
  void anErrorDeclarationRepeatsWhatWasCaptured() throws Exception {
    final var declaration = new ObjectMapper().readTree(
        "{\"epcList\":[\"https://id.gs1.org/01/49521230000139/21/A\"],"
            + "\"errorDeclaration\":{\"declarationTime\":\"2026-01-01T00:00:00Z\"}}");
    assertFalse(Gs1CheckDigits.whyCheckDigitsFail(declaration).isPresent());
  }
}
