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

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * How long a period one event index covers. An event is stored in the index of its eventTime's
 * period, {@code <prefix>-2025-03} for {@link #MONTH} and {@code <prefix>-2025} for {@link #YEAR},
 * and its document id is its hash. The index is part of the event's identity: a recapture is
 * recognised as such because its create lands on the same index and id. All events of a store
 * must therefore follow one period; the startup check refuses a store that mixes them.
 *
 * <p>Every index is one shard per copy, and a point in time opens a search context on each, so
 * the number of indices bounds how many paged queries can run at once. Month suits a store that
 * takes gigabytes a month; most stores are better served by year.
 */
public enum EventIndexPeriod {
  MONTH(Pattern.compile("\\d{4}-\\d{2}")),
  YEAR(Pattern.compile("\\d{4}"));

  private final Pattern suffix;

  EventIndexPeriod(final Pattern suffix) {
    this.suffix = suffix;
  }

  /** The index an event with this eventTime is stored in; the period is taken in UTC. */
  public String indexName(final String prefix, final OffsetDateTime eventTime) {
    final OffsetDateTime utc = eventTime.withOffsetSameInstant(ZoneOffset.UTC);
    return switch (this) {
      case MONTH -> prefix + "-" + utc.getYear() + "-" + String.format("%02d", utc.getMonthValue());
      case YEAR -> prefix + "-" + utc.getYear();
    };
  }

  /** The period whose naming this index follows, if it is an event index of this prefix at all. */
  public static Optional<EventIndexPeriod> of(final String prefix, final String index) {
    if (index == null || !index.startsWith(prefix + "-")) {
      return Optional.empty();
    }
    final String rest = index.substring(prefix.length() + 1);
    return Arrays.stream(values()).filter(p -> p.suffix.matcher(rest).matches()).findFirst();
  }
}
