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
package io.openepcis.capture.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.openepcis.service.util.Constants;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StorageServiceEventTagsTest {

  /** The tags createCaptureTags yields for a capture with GS1-Extensions: eight. */
  static Map<String, String> captureTags() {
    final Map<String, String> tags = new HashMap<>();
    tags.put(Constants.CREATED_AT, "2026-12-07T11:56:22Z");
    tags.put(Constants.EPCIS_VERSION, "VERSION_2_0_0");
    tags.put(Constants.EPCIS_FORMAT, "JSON_LD");
    tags.put(Constants.CAPTURE_ID, "e92cb552-a094-401a-aa1a-3cf209e246b3");
    tags.put(Constants.CAPTURE_ERROR_BEHAVIOUR, "proceed");
    tags.put(Constants.DEFAULT_GROUP, "benelog");
    tags.put(Constants.CAPTURED_BY, "02e1834c-c917-4786-aea8-14d606bd3415");
    tags.put(Constants.GS1_EXTENSIONS, "b2VjPWh0dHBzOi8vcmVmLm9wZW5lcGNpcy5vcmcv");
    return tags;
  }

  @Test
  void largeEventWithExtensionsStaysWithinTheStorageTagLimit() {
    final Map<String, String> tags = StorageService.eventTags(captureTags(), "ObjectEvent", "application/ld+json", 12);
    assertEquals(StorageService.MAX_OBJECT_TAGS, tags.size());
    assertFalse(tags.containsKey(Constants.GS1_EXTENSIONS));
    assertEquals("ObjectEvent", tags.get(io.openepcis.constants.EPCIS.EVENT_TYPE));
    assertEquals("12", tags.get("Event_Index"));
  }

  @Test
  void moreTagsThanStorageAllowsFailHere() {
    final Map<String, String> tags = captureTags();
    tags.put("extra", "x");
    assertThrows(IllegalStateException.class, () -> StorageService.eventTags(tags, "ObjectEvent", "application/ld+json", 1));
  }
}
