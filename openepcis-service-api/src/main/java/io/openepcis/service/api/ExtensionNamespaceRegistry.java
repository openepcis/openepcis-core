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
package io.openepcis.service.api;

import java.util.Optional;

/**
 * The extensions this server has registered, by their default prefix: operator-registered schemas
 * from the extension index and the schemas bundled with the image. A query names an extension
 * field by prefix ({@code EQ_benetag:uid}); when the request does not declare the prefix in
 * GS1-Extensions or {@code @context}, the query resolves it here. A declaration in the request
 * always wins.
 */
public interface ExtensionNamespaceRegistry {

  /** The namespace registered under this default prefix, if exactly one is. */
  Optional<String> namespaceOf(String prefix);
}
