# Local verification

The comparison used revision `a7eb91c38dea67531e29c5f57323fdb01fa5d5c5`, Java 21,
Hibernate, H2 and generated HTTP clients behind real Spring cache proxies. The
owner responses were synthetic. Each scenario started with an empty topic cache
and repeated the same one-row request without clearing it. The candidate used the
scoped URL and platform tenant zero. No deployed service or shared database was used.

## Measured calls per keyword search

| Scoped tenants | Cache | Version | Tenant POST | Tenant GET | Topic GET | Topic batch GET | SQL | Largest SQL bind count |
| ---: | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 2 | Cold | Base | 1 | 1 | 2 | 0 | 5 | 17 |
| 2 | Cold | Candidate | 1 | 0 | 0 | 1 | 4 | 18 |
| 2 | Warm | Base | 1 | 1 | 0 | 0 | 5 | 17 |
| 2 | Warm | Candidate | 1 | 0 | 0 | 0 | 4 | 18 |
| 101 | Cold | Base | 2 | 1 | 101 | 0 | 5 | 103 |
| 101 | Cold | Candidate | 2 | 0 | 0 | 2 | 4 | 9 |
| 101 | Warm | Base | 2 | 1 | 0 | 0 | 5 | 103 |
| 101 | Warm | Candidate | 2 | 0 | 0 | 0 | 4 | 9 |

Both versions used ascending ID and excluded deleted rows. The two-tenant fixture
searched for `trager hafenhilfe` and returned ID 9003 on page two of three hits.
The larger fixture added tenants 3 through 101, with only tenant 101 supplying
`Nachsorge`. Both versions returned the single hit 10101. The page, total,
tenant activity and number of displayed topics agreed. The maximum number of
parameter markers increased by one for the small example. For the larger example,
the query no longer binds every candidate agency ID. These measurements establish
request and statement counts. They do not predict production latency.

## Packaged provider on loopback

The packaged ConsultingTypeService candidate at `c7cbc1a7` ran with disposable
MariaDB and MongoDB fixtures. A signed local token represented a tenant-zero
administrator with tenant and agency admin roles. The probe used AgencyService's generated client,
cache configuration, Spring proxy and enrichment service over loopback HTTP.
It compared IDs, names, descriptions, internal identifiers and status for each
owner in German and English. Each language had a cold and a warm pass.

| Provider mode | Test data | Bulk requests | Individual requests |
| --- | --- | ---: | ---: |
| Multitenant | Owners 11 and 22 each had one topic, owner 33 had none | 2 | 6 |
| Shared | All three owners saw both topics | 0 | 2 |

All six individual multitenant requests were comparison reads against the legacy
API. The search issued one batch per language and none on a warm pass. In shared
mode, one individual read per language supplied all three owners. Every projected
field matched. No browser cookie reached the provider. Before the new route was
added, the original provider at `f3a8f934` returned HTTP 404 in its authenticated
Spring MVC test. The generated client fallback also covers 405.

The final packaged client repeated both rows against the local catalogue
runtime image. The independent provider check also mixed 40 reads per
mode across four workers and checked the public registration route,
missing tenant assignments and technical callers.

## Failure cases observed before the fixes

- The original query issued individual catalogue GETs and a separate tenant
  status GET after its tenant batch. A tenant without links could fail because
  the topic owner was unavailable. A changing assignment response selected
  agency 9002 even though the scoped discovery step had used 9001.
- Migrated MariaDB 10.11.18 prepared five statements for 100 agencies sharing one
  topic. The test target is four, including the batch load of the ten displayed
  agencies' links. The last agency also matches two different topic words.
- Spring accepted `perPage=10001` with HTTP 200. A very large page could produce
  a negative first result. SQL lacked an ID order when the sort was absent or tied.
  Page zero linked to the same first page. Non-positive sizes allowed navigation
  through empty pages.
- The old shared client discarded the distinction between an empty HTTP 204 and
  a malformed HTTP 200 without a body. The generated batch DTO initially filled
  in an omitted required array. The new tests distinguish both cases.
- A legacy topic array could contain missing IDs, duplicate IDs, null entries
  or missing labels. Six malformed inputs passed through the old cache. Each now
  fails and retries under both the current and explicit owner keys. Three malformed
  tenant responses also passed, including conflicting activity flags for the same ID.
- The old provider schema omitted the platform statistics names route. The
  old consumer lacked the new authenticated topic operation. A standard OpenAPI
  maximum on the existing page parameter failed the pinned compatibility check
  with `request-parameter-max-set`. The documented server extension preserves
  generation compatibility. Requests exceeding the new ceiling still require
  a client update before rollout.
- Anonymous and authenticated GET and POST requests to `/logout` all received
  redirects. The negative tests send valid CSRF pairs to reach the authorization
  rule. The expected responses are 401 for anonymous callers and 403 with a
  valid agency-admin bearer.
- The first full run had two failures in agency detail tests. Running
  `AgencyTenantValidatorTest` followed by `AgencyAdminServiceTest` reproduced
  both in isolation. Clearing the validator test's thread-local tenant after
  each case made all 55 pass in that order. Production detail access is unchanged.

## Reproduction

Use the repository's Java 21 wrapper and a local Docker daemon for Testcontainers.
The migration test starts a disposable database on a dynamically assigned port.

```bash
./mvnw -B -Dtest=AgencyTopicModeTest,TopicServiceTest,AgencyAdminSearchHttpTest,AgencyRouteContractTest,SearchResultLinkBuilderTest test
./mvnw -B -Dtest=AgencyAdminSearchPickerIT,AgencyAdminSearchServiceSearchIT,AgencyAdminSearchMariaDbIT,AgencyAdminSearchServiceIT,StatisticsReaderAgencyNamesIT,AgencyControllerAuthorizationIT test
./mvnw -B -Dspring.test.context.cache.maxSize=4 -DskipITs=false clean verify
python3 scripts/ci/verify-test-reports.py target/surefire-reports/TEST-*.xml
./mvnw -B checkstyle:check@validate
python3 -m pytest -q tests/contracts tests/ci
```

In `AgencyAdminSearchHttpTest`, verify the cold and warm HTTP expectations, the
100 + 1 owner split and the captured SQL. In `AgencyTopicModeTest`, check two
concurrent languages, shared deployments and the configured and legacy hosts.
The route test compares registered HTTP methods and paths to both API documents
in both directions. Its explicit exceptions cover internal, version and docs routes.

## Full verification after the host and path checks

The clean Java 21 build passed the unit and integration executions. The
repository's report checker found 1,780 distinct tests in 191 XML reports,
with zero skips, failures or errors. The two Maven executions reported
1,371 and 432 tests. They overlap by 23 cases. The total above counts each
of those cases once. The new host tests use synthetic tenant domains and
numeric addresses. The fourteen filter cases cover both exact exceptions
and similar paths that still require a tenant.

### Technical roles with a local identity provider

The separate Keycloak run initially failed one of five tests. The wizard
created agency 9128 successfully, then read it back and received HTTP 503
instead of 200. Its test double only provided the basic tenant record.
The current detail endpoint also requires the tenant policy projection.

The wizard fixture now returns the existing configured projection for tenant
7 only. The five real-token cases passed with unchanged assertions. The
separate `AgencyAdminControlsServiceTest` still verifies that missing policy
data produces an unavailable response. A second clean build ran the full
1,780 tests again and produced the same application checksum. The 33 Python
checks and 42 subtests passed again.

The native test goal repackages the application with a test profile. The
only changed JAR entry was `application.properties`, and the only changed
property was `spring.profiles.active`. The Docker check uses the saved
clean Maven package.

### Paged directory lookup from the UserService

The packaged UserService directory reader and its generated client called
the local AgencyService runtime over loopback HTTP. Both the full list
(205 agencies) and the active list (204) returned exactly the expected IDs
in order across pages 1, 2 and 3. The active count needed one request.
The same caller received no rows for a different tenant.

```text
Client JAR     90999bca07de4eaf11d1449044da94dfcaf94fb8d66ef57c410106c76f6ce591
Provider JAR   584b4d83bcc30da80a0cc7fec38ae4d70d9ad4edead606b603a2bbfefec4270d
Runtime image  sha256:69b621d95c5f3c289fdd744bc4188515793c39b540bd0bcf1fb41719512ac131
```

## Earlier focused results

- The Java 21 package build passed. The repository's report guard counted
  1,358 tests in 138 reports with zero skips, failures or errors. The packaged
  `AgencyService.jar` passed an archive integrity check and contained the new
  generated catalogue model.
- The six integration classes above passed all 84 tests in a focused JUnit
  Platform run using Maven-compiled classes. The migrated MariaDB fixture
  prepared four statements for 100 matches and returned the expected last row
  and total. Testcontainers removed the database and its cleanup container.
- Removing the technical-role and resolved-tenant checks in an isolated copy
  made two warm-cache tests fail. The cases cover a technical caller who also
  has admin roles and a caller whose effective tenant is no longer zero. A focused
  run of the HTTP search, route, CSRF, tenant resolver and search authorization
  tests passed all 67 cases with both guards in place.
- The final nine route cases also cover the UserService query parameters.
  Spring forwarded page 2, size 100 and ascending agency ID unchanged.
- The Python contract and CI suite passed 33 tests and 42 subtests. The
  ConsultingTypeService pull-request pin is
  `c7cbc1a771ea168693b25912877a0a92912242ca`.
- Redocly 2.40.0 and oasdiff 1.17.0 checked all five consumers against the
  exact provider revisions pinned by the workflow. The previous topic client
  also passed against the new provider. Both AgencyService provider documents
  passed the source compatibility check against the base revision.

## Reference and image checks

The agency admin schema repeated `type: object` next to six data protection
references. This caused the UserService generator to report illegal schemas.
The new provider test reproduced all six declarations. The schema now leaves
the type on the referenced models. The same six redundant declarations were
removed from both local consumers. Repeating the AgencyService generator
on the two forms of the schema produced the same 70 Java files after
normalizing generated timestamps.

The catalogue image scan also prompted a check of this service's Ubuntu
packages. The pinned base needed the security update for both shadow packages.
The existing package upgrade step now checks their minimum versions. The local
runtime image built with the packaged application passed the following checks.

```text
login.defs and passwd   1:4.17.4-2ubuntu3 -> 1:4.17.4-2ubuntu3.2
libc6                   2.43-2ubuntu2.8
apt                     3.2.2ubuntu0.1
```

## Checkstyle invocation

The package lifecycle and `./mvnw -B checkstyle:check@validate` use the project's
`google_checks_light.xml` for production and test sources. Both passed with zero
violations. The plugin configuration lives under the `validate` execution.
The unqualified `./mvnw -B checkstyle:check` selects Checkstyle 9.3's
`sun_checks.xml` and failed with 6,395 findings before the host and path
changes. The table compares that earlier report with direct runs of the
same ruleset at the base revision. The configured validation passed again
after the host and path changes.
The project rules and their enforcement remain unchanged.

| Sun ruleset | Base | Candidate |
| --- | ---: | ---: |
| 241 main Java files | 6,304 | 6,393 |
| 8 properties files | 2 | 2 |
| Total | 6,306 | 6,395 |
