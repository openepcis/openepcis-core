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
package io.openepcis.capture.spi;

import io.openepcis.model.epcis.EPCISEvent;
import io.smallrye.mutiny.Uni;
import java.util.Map;

/**
 * Whose event is this: a last word on the capture metadata of ONE event before it is stored.
 * The metadata of a capture is shared by all its events; an implementation that changes who
 * owns an event (metadata.capturedBy) returns a copy for that event and never mutates the
 * given map. The default keeps the capturer as the owner.
 *
 * <p>Called on the first store of an event, after validation; not on the duplicate path.
 *
 * <p>The Community Edition keeps every event with its capturer ({@link CapturerAttribution}).
 * The <a href="https://openepcis.io">OpenEPCIS Business Edition</a> by benelog implements this
 * hook for multi-tenant platforms: NFC tap records verified by the platform are filed under the
 * product owner found in the GS1 master data, and events contributed under product shares are
 * attributed to the brand owner as well, all under OpenSearch document-level security.
 */
public interface EventAttribution {

  /**
   * @param event the parsed event
   * @param metadata the capture metadata (capturedBy, alsoCapturedFor, ...), read only
   * @return the metadata to store this event with: the same map, or a copy
   */
  Uni<Map<String, Object>> attribute(EPCISEvent event, Map<String, Object> metadata);
}
