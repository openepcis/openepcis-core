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
package io.openepcis.custom.extension.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.openepcis.model.epcis.UserExtensionSchema;
import io.openepcis.repository.api.UserExtensionRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Default prefix to namespace, as a query resolves a prefix the request does not declare. */
class ExtensionPrefixRegistryTest {

  @Test
  void operatorSchemasAndCurrentBundledNamespacesWin() {
    final UserExtensionSchema acme = new UserExtensionSchema();
    acme.setNamespace("https://acme.example/epcis/");
    acme.setDefaultPrefix("acme");
    final UserExtensionSchema ownOec = new UserExtensionSchema();
    ownOec.setNamespace("https://operator.example/oec/");
    ownOec.setDefaultPrefix("oec");
    final UserExtensionRepository repository = mock(UserExtensionRepository.class);
    when(repository.getAllSchema()).thenReturn(List.of(acme, ownOec));

    final UserExtensionSchemaCache cache = new UserExtensionSchemaCache(repository, null, new ObjectMapper());
    cache.bundleDefaults = true;
    cache.postConstruct();

    assertEquals(Optional.of("https://acme.example/epcis/"), cache.namespaceOf("acme"));
    assertEquals(Optional.of("https://operator.example/oec/"), cache.namespaceOf("oec"), "operator-registered wins");
    assertEquals(Optional.of("https://ref.openepcis.org/extensions/eu/battery/"), cache.namespaceOf("eubat"),
        "the current namespace, not the legacy ref.openepcis.io one listed after it");
    assertEquals(Optional.empty(), cache.namespaceOf("nope"));
    assertEquals(Optional.empty(), cache.namespaceOf(null));
  }
}
