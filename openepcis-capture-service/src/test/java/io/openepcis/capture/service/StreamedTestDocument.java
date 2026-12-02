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

import java.nio.charset.StandardCharsets;

/** An EPCIS document with as many object events as asked for, as the streamed-body tests send it. */
final class StreamedTestDocument {
  private StreamedTestDocument() {}

  static byte[] json(int events) {
    final StringBuilder json = new StringBuilder()
        .append("{\"@context\":[\"https://ref.gs1.org/standards/epcis/2.0.0/epcis-context.jsonld\"],")
        .append("\"type\":\"EPCISDocument\",\"schemaVersion\":\"2.0\",")
        .append("\"creationDate\":\"2026-12-02T10:00:00Z\",\"epcisBody\":{\"eventList\":[");
    for (int i = 0; i < events; i++) {
      if (i > 0) {
        json.append(',');
      }
      json.append("{\"type\":\"ObjectEvent\",\"eventTime\":\"2026-12-02T10:00:00Z\",")
          .append("\"eventTimeZoneOffset\":\"+00:00\",\"action\":\"OBSERVE\",\"bizStep\":\"inspecting\",")
          .append("\"epcList\":[\"https://id.gs1.org/01/09521234000006/21/").append(i).append("\"]}");
    }
    return json.append("]}}").toString().getBytes(StandardCharsets.UTF_8);
  }
}
