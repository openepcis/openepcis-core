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
 *
 * <p>The <a href="https://openepcis.io">OpenEPCIS Business Edition</a> by benelog reads tenant and
 * user from OpenID Connect tokens and tenant hosts for multi-tenant platforms.
 */
package io.openepcis.service.api;

import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.inject.Instance;

public interface UserDetailsExtractor {
  String getUserId(SecurityIdentity securityIdentity);

  String getDefaultGroup(SecurityIdentity securityIdentity);

  String getUserId(Instance<SecurityIdentity> securityIdentity);

  String getDefaultGroup(Instance<SecurityIdentity> securityIdentity);
}
