# Agency admin search

The agency picker lets administrators combine a town, a tenant name and linked
topics in one search. An administrator can have access to many tenants. Searching that set
used to read the ID of every visible agency, bind those IDs again to collect topic
links and request a full topic catalogue per tenant, even for centres without links.

## What must remain true

- Apply the caller's role, tenant, optional tenant filter and deletion filter before
  sending any owner IDs to another service. A tenant filter can only narrow access.
- Match every normalized word. Words can match different fields or different linked
  topics. Apply sorting and page boundaries after matching and use the same predicates
  for the total. Preserve literal wildcard characters, accent folding and the existing
  empty or single-star search.
- Treat incomplete filtering metadata as a failed search. Unknown tenant IDs may be
  absent from a successful tenant batch. Keep their operational state unknown.
  Reload operational status on the next search.
- Preserve access checks on the platform statistics route while describing the same
  three response fields in the provider contract.

## Design and rollout

Read only distinct tenant and linked topic IDs in the caller's scope. Resolve tenant
names and operational status together through the existing `POST /tenant/public/ids`
in groups of at most 100 during keyword search. Retain the name and effective
approval/activity state for filtering and page rendering. Tenant names are plain
strings. Topic labels are localized.

Collect topic matches by owning tenant. A matching word contributes a correlated
`EXISTS` over agency-topic links, so one agency can match two words on two different
topics without duplicate result rows. Both the page and its count use these predicates.
The default sort is ascending agency ID. For equal values of another sort field,
ascending ID breaks the tie. A database offset beyond the JPA integer range returns
an empty page and the full matching total. Page zero and negative page numbers
represent page one in both the query and its links. A non-positive page size
keeps the total and produces no previous or next link.

The optional `GET /topic/batch/tenants` reads up to 100 positive tenant IDs.
Only platform administrators in effective tenant zero can use it in multitenant
mode. It returns localized topic fields for agency search, including inactive topics
and explicit empty catalogues. Single-domain installations share the consulting
catalogue. A technical user keeps the individual tenant reads.

1. Release the paged UserService client before enforcing the search page limit.
   The former `retrieveAllAgencies` asked for `Integer.MAX_VALUE` in one request.
   Request `field=id&order=ASC` on each page so older AgencyService instances
   also provide stable ordering during the rollout.
2. Push the ConsultingTypeService candidate before the AgencyService pull request.
   The contract workflow checks the immutable provider commit on pull requests
   and checks `dev` otherwise. Land the provider contract before integrating
   AgencyService. Existing clients continue to call `GET /topic`.
3. Configure `CONSULTING_TYPE_SERVICE_SCOPED_API_URL` using the short in-cluster
   service host after validating tenant header resolution. A dotted Kubernetes
   name can be interpreted as a tenant subdomain. With the optional setting absent,
   the configured legacy service address remains in use. In the coordinated Helm
   change, `agencyService.scopedTopicsEnabled` defaults to false. The chart
   takes the trusted short Service name from `agencyService.scopedTopicsUrl`.
   Enable the scoped client only for a multitenant, multi-domain installation
   with the matching provider. Turning it off restores the old host and
   individual requests.

The Admin user editor, consultant identity dialog and user filters request
10,000 rows. Preserve those requests. The current provider compatibility gate
rejects an added OpenAPI `maximum` on an existing unbounded query parameter.
Document the effective ceiling with `x-server-maximum` and an HTTP 400 response,
and verify the boundary with authenticated requests.

## Cache and failure handling

- Check the platform role and the resolved tenant before consulting the batch cache.
  Keep the five-field projection separate from complete `GET /topic` responses.
  The shared Caffeine cache uses one key per tenant and effective language order.
  The production defaults are 1,000 entries, five minutes idle and ten minutes
  since write. Two concurrent cold requests may independently fill a missing entry.
- Serialize the selected language cookie and browser preferences into
  `Accept-Language`, followed by German as the fallback. Forward the caller's bearer
  and the owner tenant header. Never forward a browser session cookie.
- When a bulk route returns HTTP 404 or 405, read uncached owners through the
  existing individual route. Empty `GET /topic` results can be HTTP 204 or an
  empty array. A bodyless 200 is a protocol error. The batch must include one
  explicit array per requested owner, even for an empty catalogue.
- An authorization error, transport failure or incomplete batch fails the keyword
  search. Display-only enrichment on a page without a keyword remains best effort.
  Do not retry a rejected batch through another endpoint. Tenant activity and
  restricted agency assignments are fetched again for the next search.
- A returned tenant needs an ID and a name. Reject duplicate rows for the same
  requested tenant. The optional activity and approval flags keep their existing
  defaults for older providers. A topic needs a unique ID, name and description
  before either catalogue is cached. The bulk projection also requires its status.
- The database still evaluates the caller's full scope. Work scales with distinct
  tenant/topic pairs and search words. Broad searches can have many bound values
  when many topics match. The existing tenant projection includes additional
  settings on the wire. This change uses the existing public batch contract.
