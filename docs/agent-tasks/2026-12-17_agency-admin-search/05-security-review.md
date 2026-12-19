# Security review of agency search

This review covers the search, owner requests, cache entries, page limit and
documented statistics route. The checks used synthetic identities locally.

## Authorization and tenant boundaries

- The candidate query, page and count apply the same tenant, agency assignment,
  deletion and optional tenant filters. Each restricted search reads its assigned
  IDs once. A subsequent search loads a fresh assignment. The topic predicate
  pairs each linked ID with its tenant, including installations with legacy null
  tenant IDs.
- Both the token's tenant and the resolved tenant must be zero before the batch
  cache or endpoint is available. The caller needs the existing platform
  administrator roles. A technical identity cannot use that path. Current,
  explicit and projected catalogues use separate keys. All include the effective
  language order. The cache holds catalogue data and excludes bearer tokens and
  browser cookies.
- The optional service address comes from deployment configuration. Test the
  configured in-cluster address before enabling it. An HTTP 401 or 403 cannot
  trigger a different endpoint. An unsupported route can use the existing
  individual reads under the same caller and target tenant.
- The statistics endpoint retains its existing access rule. The contract test
  compares Spring handler registrations to provider operations and a fixed set
  of internal, documentation and version endpoints. Unauthorized requests with
  an oversized search page still fail authentication or authorization first.
- The frontend and Admin send sign-out requests to Keycloak's OpenID Connect
  endpoint. AgencyService uses stateless bearer authentication. Its API contracts
  and client configurations have no AgencyService sign-out operation.

## Findings and residual limits

- **Medium, addressed.** Repeating the assignment lookup within a search could
  change the agency set between metadata discovery, results and total. A test
  changes that lookup between calls and verifies a consistent search and a fresh
  result on the next request.
- **Medium, addressed.** Missing catalogue arrays could silently drop matches.
  The generated client now preserves absence, and incomplete or duplicate topic
  data fails validation before entering the cache. An empty catalogue is valid.
- **Low, addressed.** Spring's default logout filter intercepted GET and POST
  `/logout` before the deny rule. Each request redirected to a login page,
  even for anonymous callers. The service now disables that filter. Tests
  exercise the denial directly since Spring MVC's handler registry cannot see
  a security filter.
- **Low, operational.** A broad search still inspects all distinct scoped owner
  and topic pairs. Individual owner requests are bounded. The 10,000-row ceiling
  preserves existing admin pickers. Monitor owner request counts, failure rates,
  query plans and latency when enabling the scoped endpoint. Use synthetic
  fixtures for diagnosis and keep authorization headers and user queries out of
  evidence.

## Request host and filter errors

The common onboarding check found a catalogue request that failed during domain
parsing. The same three synthetic host cases failed in this service. When a
tenant subdomain is required, a numeric address or an invalid domain now
denies the request without copying the Host value into the exception. The
filter maps a denial during resolution to HTTP 403 before calling the next
handler. Its cleanup also runs on that path. The guard is limited to resolution
so failures in subsequent handlers and unrelated resolver failures still
propagate. A valid single-label service host and a proper tenant domain keep
their existing behaviour.

Four path tests exposed substring matching in the old exception list. A longer
name and a nested path both skipped tenant resolution. A fixed set now covers only
the exact global paths and the health subtree within the servlet context. It also
removes the list allocation and URI logging on each request. All fourteen filter
tests pass, including four positive exemptions. These checks cover dispatch into
a filter chain. They do not demonstrate access to records on a deployed service.
