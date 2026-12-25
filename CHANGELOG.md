# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), the versions follow the OpenEPCIS
platform release.

## [Unreleased]

### Added
- `opensearch.templates.number-of-shards`: primary shard count for the indices the repository's
  templates create (capture-job, epc, epcis-event, epcis-query, epcis-subscription,
  epcis-percolator-queries). Absent, each template keeps its own count; existing indices are
  not changed.

## [0.9.7] - 2026-12-15

EPCIS 2.0.1 conformance of capture and query, streamed capture bodies and capture jobs that
always end.

### Added
- `EventAttribution` SPI: names the owner of an event before it is stored. (#9)
- Capture and validation accept a streamed body (`Multi<ByteBuffer>`) and never block a thread
  on the network. The body is spooled to a temporary file; a body without `Content-Length` is
  held to the capture file size limit as well. (#10, #11)
- `repository.epcis.event.index-period`: `month` (default) or `year`. The repository refuses to
  start when the store holds event indices of another period. (#20)
- `StoreBusyException` for an overloaded event store: 503 with `Retry-After` from
  `repository.epcis.store-busy-retry-after` (default 5s). Other store failures keep the status
  of the store and name no host, URI or index. (#20)
- `coordinateReferenceSystem` and `bizRules` of a sensor report are stored and returned. (#17)

### Changed
- A duplicate of a stored event from the same tenant is reported as `Duplicate EPCIS Event`
  with its position in `sequenceInEPCISDoc` and answers 409 on `POST /events`. (#13, #21)
- GS1 check digits are checked at capture and well-formed XML is required. A `sensorReport`
  with `exception` and no `type` is accepted (EPCIS 2.0.1 7.3.7.1.2). Extensions without a
  registered schema are accepted. (#21)
- `GET /events/{eventID}`, stream subscriptions, `persistentDisposition`, error declaration
  reasons and the CBV values of a TransformationEvent honour `GS1-EPC-Format` and
  `GS1-CBV-XML-Format`. (#22)
- `EQ_source_<type>`, `EQ_destination_<type>` and `EQ_bizTransaction_<type>` take the type from
  the parameter name (EPCIS 2.0 8.2.7.1) and match type and value in the same list entry. (#22)
- List values split at `|` (EPCIS 2.0 12.8.5); a comma stays part of the value. (#22)
- Digital Links are answered percent-encoded, including those stored before; queries match
  both forms. EPCs without a Digital Link are registered by URN or as captured. (#22)
- Distinct-value lists page with a range filter, hold no point in time and list only events
  that carry the field. A sorted walk falls back to `search_after` when the point-in-time pool
  is full. (#21)
- `RuleContext` no longer carries `documentEventIds`; the capture message carries event IDs
  only for an error declaration. (#15)
- The OpenSearch index templates keep multi-fields and `ignore_above`. Existing indices need
  the `sensorReport.stringValue.keyword` mapping added and an `update_by_query`. (#21)

### Fixed
- An extension field with an undefined namespace prefix is refused with a 400 at any depth;
  such an event was lost before and the capture job ended with a 500. (#27)
- The capture job is written before the 202 is answered. A document that fails to parse ends
  its job as failed. An S3 upload is retried only when its stream can be read again. (#14)
- The capture message carries a snapshot of the event IDs; the live list could fail
  serialisation and leave the capture job unfinished. (#12)
- Events above 4 KB are stored when the capture carries a `GS1-Extensions` header. (#17)
- Named queries and subscriptions are visible right after they are written. (#18)
- A race on creating a named query answers 409. (#21)
- `perPage` and `nextPageToken` are kept out of the filters of every top-level event list.
  (#19)
- Extension-field queries match what capture stores. (#9)
- A webhook stream subscription without `signatureToken` is delivered unsigned; subscription
  status updates retry on a version conflict. (#22)
- EPCIS 1.2 XML capture. (#21)
- A user extension schema that does not load is logged with its namespace and source. (#8)

## [0.9.4]

First public release under Apache-2.0, as the core of the OpenEPCIS Community Edition.

### Included
- Capture (Kafka), query with named queries, streaming and scheduled subscriptions, OpenSearch
  persistence, local and S3 document storage, event validation, user extension schemas.
- Single-tenant defaults: `SingleClientOpenSearchClient` and `DefaultUserDetailsExtractor`.
- Interfaces with open defaults for what the Business edition adds: `CaptureAuthorization`,
  `StoredEventListener`, `RuleSettings.Resolver`, `CallerTags`, `QueryScope`,
  `WebhookDestinationPolicy`.
- Offline validation: the EPCIS JSON schema and JSON-LD context are bundled.

### Fixed
- An unnamed event query answers with `queryName` `SimpleEventQuery`.
- A document whose `epcClass` is not a GS1 class identifier is rejected in validation instead
  of failing at persistence.

### Not included
- Authentication, multi-tenancy and document-level security, possession, commissioning
  register and rules, per-tenant settings and meters, the webhook destination guard, access
  tiers of the extension schemas, Azure Blob storage, the GS1 Germany service platform client,
  the legacy Elasticsearch backend. They live in the Business edition.
