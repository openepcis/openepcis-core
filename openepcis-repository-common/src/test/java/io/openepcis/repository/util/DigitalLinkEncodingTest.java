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
package io.openepcis.repository.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.openepcis.repository.model.EpcES;
import org.junit.jupiter.api.Test;

/** Digital Links are answered with their values percent-encoded, whatever form was stored. */
class DigitalLinkEncodingTest {

  private static final String ENCODED = "https://id.gs1.org/01/09521234000013/21/A%21%27%28%29%2A%2B%2C%3A%3B%3D%2FB";

  @Test
  void storedBeforeTheEncodingIsAnsweredEncoded() {
    final EpcES epc = new EpcES("urn:epc:id:sgtin:9521234.000001.A!'()*+,:;=%2FB", "urn:epc:id:sgtin:9521234.000001.A!'()*+,:;=%2FB",
        "https://id.gs1.org/01/09521234000013/21/A!'()*+,:;=%2FB");
    assertEquals(ENCODED, EPCFormatUtil.translatedDigitalLink(epc));
  }

  @Test
  void storedEncodedStaysAsItIs() {
    final EpcES epc = new EpcES(ENCODED, "urn:epc:id:sgtin:9521234.000001.A!'()*+,:;=%2FB", ENCODED);
    assertEquals(ENCODED, EPCFormatUtil.translatedDigitalLink(epc));
  }

  @Test
  void withoutDigitalLinkTheCapturedFormStays() {
    final EpcES epc = new EpcES("urn:epc:id:gid:95100000.12345.1", "urn:epc:id:gid:95100000.12345.1", null);
    assertEquals("urn:epc:id:gid:95100000.12345.1", EPCFormatUtil.translatedDigitalLink(epc));
  }
}
