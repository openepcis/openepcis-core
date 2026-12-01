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
import io.quarkus.arc.DefaultBean;
import io.smallrye.mutiny.Uni;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.Map;

/**
 * Every event belongs to whoever captured it: the Community Edition default. The OpenEPCIS
 * Business Edition replaces it with owner attribution from the master data.
 */
@DefaultBean
@ApplicationScoped
public class CapturerAttribution implements EventAttribution {

  @Override
  public Uni<Map<String, Object>> attribute(final EPCISEvent event, final Map<String, Object> metadata) {
    return Uni.createFrom().item(metadata);
  }
}
