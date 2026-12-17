package de.caritas.cob.agencyservice.api.admin.service.agency;

import com.google.common.collect.Lists;
import de.caritas.cob.agencyservice.api.admin.hallink.SearchResultLinkBuilder;
import de.caritas.cob.agencyservice.api.admin.service.UserAdminService;
import de.caritas.cob.agencyservice.api.service.TenantService;
import de.caritas.cob.agencyservice.topicservice.generated.web.model.TopicDTO;
import de.caritas.cob.agencyservice.api.tenant.TenantContext;
import de.caritas.cob.agencyservice.api.util.AuthenticatedUser;
import de.caritas.cob.agencyservice.api.model.AgencyAdminSearchResultDTO;
import de.caritas.cob.agencyservice.api.model.AgencyStatusResponseDTO;
import de.caritas.cob.agencyservice.api.model.SearchResultLinks;
import de.caritas.cob.agencyservice.api.model.Sort;
import de.caritas.cob.agencyservice.api.model.Sort.OrderEnum;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;

import de.caritas.cob.agencyservice.api.repository.agency.AgencyRepository;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopic;
import jakarta.persistence.EntityManager;
import org.hibernate.Hibernate;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import de.caritas.cob.agencyservice.api.admin.service.AgencyAvailabilityService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
@Slf4j
@RequiredArgsConstructor
public class AgencyAdminSearchService {

  protected static final String NAME_SEARCH_FIELD = "name";
  protected static final String POST_CODE_SEARCH_FIELD = "postCode";
  protected static final String CITY_SEARCH_FIELD = "city";
  protected static final String TENANT_ID_SEARCH_FIELD = "tenantId";
  protected static final String DELETE_DATE_FIELD = "deleteDate";
  protected static final char LIKE_ESCAPE = '!';
  protected final @NonNull EntityManagerFactory entityManagerFactory;

  protected final @NonNull AuthenticatedUser authenticatedUser;

  protected final @NonNull UserAdminService userAdminService;

  @Autowired(required = false)
  private AgencyTopicEnrichmentService agencyTopicEnrichmentService;

  @Autowired(required = false)
  private TenantService tenantService;

  @Autowired(required = false)
  private AgencyAvailabilityService availabilityService;

  private AgencyRepository agencyRepository;

  @Value("${feature.topics.enabled}")
  private boolean topicsFeatureEnabled;

  @Value("${multitenancy.enabled:false}")
  private boolean multitenancyEnabled;

  /**
   * Searches for agencies by a given keyword, limits the result by perPage and generates a
   * {@link AgencyAdminSearchResultDTO} containing hal links.
   *
   * @param keyword the keyword to search for
   * @param page    the current requested page
   * @param perPage the amount of items in one page
   * @return the result list
   */
  public AgencyAdminSearchResultDTO searchAgencies(final String keyword, final Integer page,
      final Integer perPage, Sort sort) {
    return searchAgencies(keyword, page, perPage, sort, false);
  }

  public AgencyAdminSearchResultDTO searchAgencies(final String keyword, final Integer page,
      final Integer perPage, Sort sort, boolean excludeDeleted) {
    return searchAgencies(keyword, page, perPage, sort,
        new AgencySearchFilter(excludeDeleted, null));
  }

  /** The keyword also matches the agency's topic names (Fachbereich). */
  public AgencyAdminSearchResultDTO searchAgencies(final String keyword, final Integer page,
      final Integer perPage, Sort sort, AgencySearchFilter filter) {
    SearchResult<Agency> queryResult = new SearchResult<>(Lists.newArrayList(), 0L);
    var tokens = AdminSearchText.tokens(keyword);
    boolean withKeyword = !tokens.isEmpty();
    Map<Long, Optional<String>> tenantNames = new HashMap<>();
    Map<Long, Boolean> tenantActivity = new HashMap<>();
    Map<Long, List<TopicDTO>> topicsByTenant = new HashMap<>();

    try (EntityManager entityManager = entityManagerFactory.createEntityManager()) {
      var agencyAdminSearch = AgencyAdminSearch.builder()
          .keyword(keyword)
          .pageNumber(page)
          .pageSize(perPage)
          .sortField(sort != null && sort.getField() != null ? sort.getField().getValue() : null)
          .ascending(
              sort != null && sort.getOrder() != null ? sort.getOrder().equals(OrderEnum.ASC)
                  : true)
          .excludeDeleted(filter.excludeDeleted())
          .tenantId(filter.tenantId())
          .build();
      if (withKeyword) {
        resolveTokenMatches(entityManager, agencyAdminSearch, tokens, tenantNames, tenantActivity,
            topicsByTenant);
      }
      queryResult = withKeyword
          ? searchAgenciesByKeyword(entityManager, agencyAdminSearch)
          : searchAgenciesWithoutKeywordFilter(entityManager, agencyAdminSearch);
      // No fetch-join in the paged queries: collection fetch + setMaxResults pages in memory.
      // Load the topics here while the entity manager is open; @BatchSize batches them.
      queryResult.getResult().forEach(agency -> Hibernate.initialize(agency.getAgencyTopics()));
    }

    var agencies = queryResult.getResult();
    if (topicsFeatureEnabled) {
      if (withKeyword) {
        agencyTopicEnrichmentService.enrichAgenciesWithResolvedTopics(agencies, topicsByTenant);
      } else {
        agencyTopicEnrichmentService.enrichAgenciesWithTopics(agencies);
      }
    }

    Map<Long, AgencyStatusResponseDTO> availability = !withKeyword && availabilityService != null
        ? availabilityService.getAvailabilities(agencies) : Collections.emptyMap();
    var resultList = agencies.stream()
        .map(agency -> {
          var dto = new AgencyAdminFullResponseDTOBuilder(agency).fromAgency();
          if (dto.getEmbedded() != null) {
            var status = availability.get(agency.getId());
            if (status == null) {
              Boolean active = agency.getTenantId() == null && withKeyword
                  ? Boolean.TRUE : tenantActivity.get(agency.getTenantId());
              status = AgencyAvailabilityService.snapshot(agency, active);
            }
            AgencyAvailabilityService.enrich(dto.getEmbedded(), status);
          }
          if (dto.getEmbedded() != null && agency.getTenantId() != null) {
            dto.getEmbedded().setTenantName(tenantNames
                .computeIfAbsent(agency.getTenantId(), this::tenantName).orElse(null));
          }
          return dto;
        })
        .toList();

    SearchResultLinks searchResultLinks = SearchResultLinkBuilder.getInstance()
        .withPage(page)
        .withPerPage(perPage)
        .withTotalResults(queryResult.getTotalSize().intValue())
        .withKeyword(keyword)
        .buildSearchResultLinks();

    return new AgencyAdminSearchResultDTO()
        .embedded(resultList)
        .links(searchResultLinks)
        .total(queryResult.getTotalSize().intValue());
  }

  /** Best effort: a tenant name that cannot be resolved leaves the field empty, never fails. */
  private Optional<String> tenantName(Long tenantId) {
    if (tenantService == null) {
      return Optional.empty();
    }
    try {
      var tenant = tenantService.getRestrictedTenantDataByTenantId(tenantId);
      return Optional.ofNullable(tenant == null ? null : tenant.getName());
    } catch (RuntimeException exception) {
      log.warn("Could not resolve the name of tenant {} for the agency search", tenantId);
      return Optional.empty();
    }
  }

  /** Resolve owner metadata only for agencies already inside all caller/listing predicates. */
  private void resolveTokenMatches(EntityManager em, AgencyAdminSearch search, List<String> tokens,
      Map<Long, Optional<String>> tenantNames, Map<Long, Boolean> tenantActivity,
      Map<Long, List<TopicDTO>> topics) {
    var cb = em.getCriteriaBuilder();
    var query = cb.createTupleQuery();
    var root = query.from(Agency.class);
    // Include tenants without links for tenant-name matching. Repeated links collapse in the DB.
    Expression<Long> topicId = topicsFeatureEnabled
        ? root.join("agencyTopics", JoinType.LEFT).get("topicId") : cb.nullLiteral(Long.class);
    query.select(cb.tuple(root.get(TENANT_ID_SEARCH_FIELD), topicId)).distinct(true)
        .where(agenciesWithoutKeywordFilterPredicates(search, cb, root));
    Map<Long, Set<Long>> linkedTopics = new HashMap<>();
    for (var row : em.createQuery(query).getResultList()) {
      Long tenant = row.get(0, Long.class);
      Long linkedId = row.get(1, Long.class);
      if (tenant != null) {
        tenantNames.put(tenant, Optional.empty());
      }
      if (linkedId != null) {
        linkedTopics.computeIfAbsent(tenant, ignored -> new HashSet<>()).add(linkedId);
      }
    }

    Map<Long, String> foldedTenants = new HashMap<>();
    if (!tenantNames.isEmpty()) {
      if (tenantService == null) {
        throw new IllegalStateException("Tenant metadata is required for agency search");
      }
      var ids = tenantNames.keySet().stream().sorted().toList();
      tenantService.getRestrictedTenantDataByTenantIds(ids).forEach(tenant -> {
        Long id = tenant.getId();
        if (id == null) {
          throw new IllegalStateException("Tenant owner returned no tenant ID");
        }
        if (tenantNames.containsKey(id)) {
          // Unknown IDs may be absent. Returned rows carry both the name and current status.
          if (tenant.getName() == null || tenantActivity.containsKey(id)) {
            throw new IllegalStateException("Tenant owner returned an incomplete or duplicate tenant");
          }
          tenantNames.put(id, Optional.of(tenant.getName()));
          tenantActivity.put(id, !TenantService.isUnavailable(tenant));
          foldedTenants.put(id, AdminSearchText.fold(tenant.getName()));
        }
      });
    }
    Map<Long, Map<Long, String>> foldedTopics = new HashMap<>();
    if (!linkedTopics.isEmpty()) {
      if (agencyTopicEnrichmentService == null) {
        throw new IllegalStateException("Topic metadata is required for agency search");
      }
      topics.putAll(agencyTopicEnrichmentService.catalogues(linkedTopics.keySet(), true));
      topics.forEach((tenant, catalogue) -> {
        var linked = linkedTopics.get(tenant);
        Map<Long, String> names = new HashMap<>();
        catalogue.stream().filter(topic -> linked.contains(topic.getId()))
            .forEach(topic -> names.put(topic.getId(), AdminSearchText.fold(topic.getName())));
        foldedTopics.put(tenant, names);
      });
    }
    search.setTokenMatches(tokens.stream().map(token -> {
      Set<Long> matchingTenants = new HashSet<>();
      foldedTenants.forEach((id, name) -> {
        if (name.contains(token)) {
          matchingTenants.add(id);
        }
      });
      Map<Long, Set<Long>> topicIds = new HashMap<>();
      foldedTopics.forEach((tenant, names) -> {
        if (!matchingTenants.contains(tenant)) {
          names.forEach((id, name) -> {
            if (name.contains(token)) {
              topicIds.computeIfAbsent(tenant, ignored -> new HashSet<>()).add(id);
            }
          });
        }
      });
      return new AgencyAdminSearch.TokenMatches(token, matchingTenants, topicIds);
    }).toList());
  }

  /**
   * Empty = every tenant. With multitenancy, tenant 0 widens the scope only for a platform admin or
   * the technical user; any other tenant-0 caller stays in tenant 0 and sees no other tenant.
   */
  private Optional<Long> scopedTenantId() {
    Long tenantId = authenticatedUser.getTenantId();
    if (tenantId == null) {
      tenantId = TenantContext.getCurrentTenant();
    }
    if (tenantId == null) {
      // Only without multitenancy; with it, the tenant-support subclass filters by TenantContext.
      return Optional.empty();
    }
    if (tenantId.equals(0L) && (!multitenancyEnabled
        || authenticatedUser.isPlatformAdmin() || authenticatedUser.isTechnicalUser())) {
      return Optional.empty();
    }
    return Optional.of(tenantId);
  }

  public SearchResult<Agency> searchAgenciesByKeyword(EntityManager entityManager,
      AgencyAdminSearch agencyAdminSearch) {
    CriteriaBuilder criteriaBuilder = entityManager.getCriteriaBuilder();

    CriteriaQuery<Agency> criteriaQuery = criteriaBuilder.createQuery(Agency.class);
    Root<Agency> root = criteriaQuery.from(Agency.class);
    root.alias("agency");

    Predicate[] searchAgenciesWithKeywordFilterPredicate = createSearchAgenciesWithKeywordFilterPredicate(
        agencyAdminSearch, criteriaBuilder, root, criteriaQuery);

    criteriaQuery.where(searchAgenciesWithKeywordFilterPredicate);

    var agencies = applySortingAndPagination(entityManager, agencyAdminSearch,
        criteriaBuilder, criteriaQuery, root);

    CriteriaQuery<Long> countQuery = criteriaBuilder.createQuery(Long.class);
    Root<Agency> countRoot = countQuery.from(Agency.class);
    countQuery.select(criteriaBuilder.count(countRoot)).where(
        createSearchAgenciesWithKeywordFilterPredicate(
            agencyAdminSearch, criteriaBuilder, countRoot, countQuery));
    Long totalResultSize = entityManager.createQuery(countQuery).getSingleResult();
    return new SearchResult<>(agencies, totalResultSize);
  }

  protected Predicate[] createSearchAgenciesWithKeywordFilterPredicate(
      AgencyAdminSearch agencyAdminSearch, CriteriaBuilder criteriaBuilder,
      Root<Agency> root, CriteriaQuery<?> query) {
    var filters = agenciesWithoutKeywordFilterPredicates(agencyAdminSearch, criteriaBuilder, root);
    var predicates = java.util.Arrays.copyOf(filters, filters.length + 1);
    predicates[filters.length] = keywordSearchPredicate(agencyAdminSearch, criteriaBuilder, root,
        query);
    return predicates;
  }

  public SearchResult<Agency> searchAgenciesWithoutKeywordFilter(EntityManager entityManager,
      AgencyAdminSearch agencyAdminSearch) {
    CriteriaBuilder criteriaBuilder = entityManager.getCriteriaBuilder();
    CriteriaQuery<Agency> criteriaQuery = criteriaBuilder.createQuery(Agency.class);
    Root<Agency> root = criteriaQuery.from(Agency.class);
    root.alias("agency");

    criteriaQuery.where(
        agenciesWithoutKeywordFilterPredicates(agencyAdminSearch, criteriaBuilder, root));

    var agencies = applySortingAndPagination(entityManager, agencyAdminSearch,
        criteriaBuilder, criteriaQuery, root);

    CriteriaQuery<Long> countQuery = criteriaBuilder.createQuery(Long.class);
    Root<Agency> countRoot = countQuery.from(Agency.class);
    countQuery.select(criteriaBuilder.count(countRoot)).where(
        agenciesWithoutKeywordFilterPredicates(agencyAdminSearch, criteriaBuilder, countRoot));
    Long totalResultSize = entityManager.createQuery(countQuery).getSingleResult();
    return new SearchResult<>(agencies, totalResultSize);
  }

  protected Predicate[] agenciesWithoutKeywordFilterPredicates(
      AgencyAdminSearch agencyAdminSearch, CriteriaBuilder criteriaBuilder, Root<Agency> root) {
    return new Predicate[]{
        searchFilterPredicate(agencyAdminSearch, criteriaBuilder, root),
        agencyAdminFilterPredicate(criteriaBuilder, root, agencyAdminSearch)};
  }

  /** The optional filters; they are ANDed with the role scope, so they can only narrow it. */
  protected Predicate searchFilterPredicate(AgencyAdminSearch agencyAdminSearch,
      CriteriaBuilder criteriaBuilder, Root<Agency> root) {
    Predicate notDeleted = agencyAdminSearch.isExcludeDeleted()
        ? criteriaBuilder.isNull(root.get(DELETE_DATE_FIELD))
        : criteriaBuilder.conjunction();
    Predicate inTenant = agencyAdminSearch.getTenantId() != null
        ? criteriaBuilder.equal(root.get(TENANT_ID_SEARCH_FIELD), agencyAdminSearch.getTenantId())
        : criteriaBuilder.conjunction();
    return criteriaBuilder.and(notDeleted, inTenant);
  }

  /**
   * The caller's role scope on agencies, exactly as this search applies it without keyword and
   * filters: tenant scope, and for a restricted agency admin only the agencies they administer.
   * Other admin reads about agencies (the case sharing log, ORISO-Frontend#2494) reuse it so their
   * scope cannot drift from the search.
   */
  public Predicate callerScopePredicate(CriteriaBuilder criteriaBuilder, Root<Agency> root) {
    return agencyAdminFilterPredicate(criteriaBuilder, root);
  }

  Predicate agencyAdminFilterPredicate(CriteriaBuilder criteriaBuilder, Root<Agency> root) {
    return agencyAdminFilterPredicate(criteriaBuilder, root, AgencyAdminSearch.builder().build());
  }

  Predicate agencyAdminFilterPredicate(CriteriaBuilder criteriaBuilder, Root<Agency> root,
      AgencyAdminSearch search) {
    Predicate tenantScopePredicate = tenantScopePredicate(criteriaBuilder, root);
    if (authenticatedUser.hasRestrictedAgencyPriviliges()) {
      var adminAgencyIds = search.assignedAgencies(authenticatedUser.requireUserId(),
          userAdminService::getAdminUserAgencyIds);
      if (!adminAgencyIds.isEmpty()) {
        return criteriaBuilder.and(
            tenantScopePredicate, createPredicateForAgencyAdmin(criteriaBuilder, root, adminAgencyIds));
      } else {
        return alwaysFalsePredicate(criteriaBuilder);
      }
    } else {
      return tenantScopePredicate;
    }
  }

  private Predicate tenantScopePredicate(CriteriaBuilder criteriaBuilder, Root<Agency> root) {
    Optional<Long> tenantId = scopedTenantId();
    return tenantId.isPresent()
        ? criteriaBuilder.equal(root.get(TENANT_ID_SEARCH_FIELD), tenantId.get())
        : alwaysTruePredicate(criteriaBuilder);
  }

  private Predicate alwaysFalsePredicate(CriteriaBuilder criteriaBuilder) {
    return criteriaBuilder.equal(criteriaBuilder.literal(1), criteriaBuilder.literal(2));
  }

  private Predicate alwaysTruePredicate(CriteriaBuilder criteriaBuilder) {
    return criteriaBuilder.conjunction();
  }


  protected Predicate createPredicateForAgencyAdmin(CriteriaBuilder criteriaBuilder,
      Root<Agency> root, Collection<Long> adminAgencyIds) {
    return criteriaBuilder.and(root.get("id").in(adminAgencyIds));
  }

  private List<Agency> applySortingAndPagination(EntityManager entityManager,
      AgencyAdminSearch agencyAdminSearch,
      CriteriaBuilder criteriaBuilder, CriteriaQuery<Agency> criteriaQuery, Root<Agency> root) {
    addOrderBy(agencyAdminSearch, criteriaBuilder, criteriaQuery, root);

    // Pagination. Page size and page number arrive straight from query parameters, so both can
    // be negative. Only the zero case was handled, and a negative size reached
    // setMaxResults() and surfaced as a 500 ("Max results cannot be negative"). Non-positive
    // size now means no results, and a non-positive page number means the first page — the same
    // contract the zero case already had (#206).
    long firstResult = agencyAdminSearch.getPageNumber() <= 1 ? 0L
        : (agencyAdminSearch.getPageNumber() - 1L) * agencyAdminSearch.getPageSize();
    return agencyAdminSearch.getPageSize() <= 0 || firstResult > Integer.MAX_VALUE
        ? Lists.newArrayList()
        : entityManager.createQuery(criteriaQuery)
            .setFirstResult((int) firstResult)
            .setMaxResults(agencyAdminSearch.getPageSize())
            .getResultList();
  }

  /** Paged callers need a unique order even when the requested field contains ties. */
  private void addOrderBy(AgencyAdminSearch search, CriteriaBuilder cb, CriteriaQuery<Agency> query,
      Root<Agency> root) {
    String field = search.getSortField();
    if (field == null || field.isEmpty()) {
      query.orderBy(cb.asc(root.get("id")));
      return;
    }
    Path<String> path = root.get(field);
    Expression<?> value = String.class.equals(path.getJavaType()) ? cb.lower(path) : path;
    Order primary = search.isAscending() ? cb.asc(value) : cb.desc(value);
    query.orderBy("id".equals(field) ? List.of(primary) : List.of(primary, cb.asc(root.get("id"))));
  }

  protected Predicate keywordSearchPredicate(AgencyAdminSearch agencyAdminSearch,
      CriteriaBuilder criteriaBuilder, Root<Agency> root, CriteriaQuery<?> query) {
    var matches = agencyAdminSearch.getTokenMatches();
    if (matches.isEmpty()) {
      matches = AdminSearchText.tokens(agencyAdminSearch.getKeyword()).stream()
          .map(token -> new AgencyAdminSearch.TokenMatches(token, Set.of(), Map.of())).toList();
    }
    return criteriaBuilder.and(matches.stream().map(match -> {
      Predicate text = keywordTextPredicate(match.token(), criteriaBuilder, root);
      Predicate tenant = match.tenantIds().isEmpty() ? criteriaBuilder.disjunction()
          : root.get("tenantId").in(match.tenantIds());
      Predicate topic = linkedTopicMatches(match.topicIdsByTenant(), criteriaBuilder, root, query);
      return criteriaBuilder.or(text, tenant, topic);
    }).toArray(Predicate[]::new));
  }

  /** One EXISTS per word allows two words to match different topics without duplicating agencies. */
  private Predicate linkedTopicMatches(Map<Long, Set<Long>> idsByTenant, CriteriaBuilder cb,
      Root<Agency> agency, CriteriaQuery<?> query) {
    if (idsByTenant.isEmpty()) {
      return cb.disjunction();
    }
    var exists = query.subquery(Long.class);
    var link = exists.from(AgencyTopic.class);
    var tenant = agency.<Long>get(TENANT_ID_SEARCH_FIELD);
    List<Predicate> matches = new ArrayList<>();
    idsByTenant.forEach((id, ids) -> matches.add(cb.and(
        id == null ? cb.isNull(tenant) : cb.equal(tenant, id),
        link.get("topicId").in(ids))));
    exists.select(link.get("id")).where(cb.equal(link.get("agency"), agency),
        cb.or(matches.toArray(Predicate[]::new)));
    return cb.exists(exists);
  }

  private Predicate keywordTextPredicate(String keyword, CriteriaBuilder cb, Root<Agency> root) {
    String pattern = "%" + escapeLikeWildcards(keyword) + "%";
    var fields = new ArrayList<Expression<String>>();
    fields.add(root.get("id").as(String.class));
    for (String field : List.of(NAME_SEARCH_FIELD, "street", POST_CODE_SEARCH_FIELD, CITY_SEARCH_FIELD)) {
      fields.add(root.get(field));
    }
    return cb.or(fields.stream().map(field -> cb.like(
        cb.function("admin_search_text", String.class, field), pattern, LIKE_ESCAPE))
        .toArray(Predicate[]::new));
  }

  /** A typed "%" or "_" is text, not a wildcard; "!" because MariaDB mangles a backslash. */
  static String escapeLikeWildcards(String text) {
    return text.replace("!", "!!").replace("%", "!%").replace("_", "!_");
  }


}
