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
package io.openepcis.query.service.validator;

import java.net.URI;
import java.util.Optional;

/**
 * Whether a webhook subscription may deliver to a destination. Asked when the subscription is
 * made and again right before each delivery. The Community Edition delivers to any destination
 * ({@link AnyWebhookDestination}).
 *
 * <p>The <a href="https://openepcis.io">OpenEPCIS Business Edition</a> by benelog refuses webhook
 * destinations inside the server's network (loopback, private, link-local addresses), at
 * subscription time and again before each delivery.
 */
public interface WebhookDestinationPolicy {

  /** Why the destination is refused, or empty when it may be delivered to. */
  Optional<String> refusal(URI destination);
}
