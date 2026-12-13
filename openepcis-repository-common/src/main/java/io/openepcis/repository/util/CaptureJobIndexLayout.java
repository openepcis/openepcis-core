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
import java.util.List;

/**
 * Where capture jobs are stored. A job is written under its captureID to the index of the month
 * it was created in, and read from there by id, so writers and readers must agree on the name.
 *
 * <p>{@link #SHARED}: one index a month for all tenants, {@code <prefix>-2026-12}; the tenant is
 * the job's {@code defaultGroup} field, and every read filters by it. The number of indices no
 * longer grows with the number of tenants.
 *
 * <p>{@link #TENANT}: the layout before, {@code <prefix>-<tenant>-2026-12}, ten shards per tenant
 * and month. Kept for the rollout only: the deployments that write one job (the one that accepts
 * the capture and the ones that finish it) are updated one after the other and must keep writing
 * to the same index until all of them can read both layouts. To be removed with
 * {@code repository.capture.job.index-layout} once no index of this layout is left.
 */
public enum CaptureJobIndexLayout {
  SHARED,
  TENANT;

  /** The index a job of this tenant, created at this time, is stored in. */
  public String indexName(final String prefix, final OffsetDateTime createdAt, final String tenant) {
    return switch (this) {
      case SHARED -> EventIndexPeriod.MONTH.indexName(prefix, createdAt);
      case TENANT -> RollingIndexUtil.getRollingIndexName(prefix, createdAt, tenant);
    };
  }

  /**
   * The indices a job created shortly before {@code now} can be in: this month's and last
   * month's. A status is asked for right after the capture, so older months are left to a search.
   */
  public List<String> recentIndices(final String prefix, final String tenant, final OffsetDateTime now) {
    return List.of(indexName(prefix, now, tenant), indexName(prefix, now.minusMonths(1), tenant));
  }
}
