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

import io.openepcis.constants.EPCISFormat;
import io.openepcis.constants.EPCISVersion;
import org.junit.jupiter.api.Test;

/** A capture with GS1-EPCIS-Version 1.2.0 and an XML body finds the EPCIS 1.2 service. */
class CaptureXMLVersion12SupportTest {

  @Test
  void xmlOneTwoIsSupported() {
    final CaptureXMLVersion12EventService service = new CaptureXMLVersion12EventService();
    assertTrue(service.isSupported(EPCISFormat.XML, EPCISVersion.VERSION_1_2_0));
    assertFalse(service.isSupported(EPCISFormat.XML, EPCISVersion.VERSION_2_0_0));
    assertFalse(service.isSupported(EPCISFormat.JSON_LD, EPCISVersion.VERSION_1_2_0));
  }
}
