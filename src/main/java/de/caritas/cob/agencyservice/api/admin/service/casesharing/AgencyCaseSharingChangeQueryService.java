package de.caritas.cob.agencyservice.api.admin.service.casesharing;

import de.caritas.cob.agencyservice.api.admin.service.agency.AgencyAdminSearchService;
import de.caritas.cob.agencyservice.api.model.AgencyCaseSharingChangeDTO;
import de.caritas.cob.agencyservice.api.model.AgencyCaseSharingChangeDTO.SourceEnum;
import de.caritas.cob.agencyservice.api.model.AgencyCaseSharingChangeListDTO;
import de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChange;
import de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeActorKind;
import de.caritas.cob.agencyservice.api.service.TenantService;
import de.caritas.cob.agencyservice.config.security.TechnicalServiceIdentity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Paged read of the case sharing change log for the Admin "Logs" area (ORISO-Frontend#2494).
 *
 * <p>Scope: every row is joined to its current agency by id, recorded tenant and the agency's
 * creation time (ids are reused after a purge), and filtered with {@link
 * AgencyAdminSearchService#callerScopePredicate}, the same role scope as the agency search {@code
 * GET /agencyadmin/agencies}. Like that search it runs on its own entity manager, outside the
 * Hibernate tenant filter, so the predicate alone decides.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AgencyCaseSharingChangeQueryService {

  public static final int DEFAULT_PER_PAGE = 20;
  public static final int MAX_PER_PAGE = 100;

  /** Fixed wire shape: seconds, UTC, trailing Z. */
  private static final DateTimeFormatter CHANGED_AT =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'");

  private final @NonNull EntityManagerFactory entityManagerFactory;
  private final @NonNull AgencyAdminSearchService agencyAdminSearchService;
  private final @NonNull TenantService tenantService;
  private final @NonNull TechnicalServiceIdentity technicalServiceIdentity;

  /**
   * One page of changes, newest first.
   *
   * @param filter optional filters, each narrows the caller's scope only
   * @param page 0-based page, null = 0
   * @param perPage entries per page, null = 20, capped at 100
   */
  public AgencyCaseSharingChangeListDTO findChanges(
      AgencyCaseSharingChangeFilter filter, Integer page, Integer perPage) {
    var effectiveFilter = filter == null ? AgencyCaseSharingChangeFilter.none() : filter;
    int pageNumber = page == null ? 0 : Math.max(0, page);
    int pageSize = perPage == null ? DEFAULT_PER_PAGE : Math.clamp(perPage, 1, MAX_PER_PAGE);

    long total;
    List<Tuple> rows = List.of();
    // The database work ends here: the entity manager (and its connection) is closed before
    // TenantService is called for the Träger names.
    try (EntityManager entityManager = entityManagerFactory.createEntityManager()) {
      var cb = entityManager.getCriteriaBuilder();

      var countQuery = cb.createQuery(Long.class);
      var countChange = countQuery.from(AgencyCaseSharingChange.class);
      var countAgency = countQuery.from(Agency.class);
      countQuery.select(cb.count(countChange))
          .where(scope(cb, countChange, countAgency, effectiveFilter));
      total = entityManager.createQuery(countQuery).getSingleResult();

      if (total > (long) pageNumber * pageSize) {
        var query = cb.createTupleQuery();
        var change = query.from(AgencyCaseSharingChange.class);
        var agency = query.from(Agency.class);
        query.multiselect(change.alias("change"), agency.get("name").alias("agencyName"))
            .where(scope(cb, change, agency, effectiveFilter))
            .orderBy(cb.desc(change.get("changedAt")), cb.desc(change.get("id")));
        rows = entityManager.createQuery(query)
            .setFirstResult(pageNumber * pageSize)
            .setMaxResults(pageSize)
            .getResultList();
      }
    }
    var tenantNames = tenantNames(rows);
    List<AgencyCaseSharingChangeDTO> entries = new ArrayList<>();
    rows.forEach(row -> entries.add(toDto(row, tenantNames)));
    return new AgencyCaseSharingChangeListDTO().total(total).entries(entries);
  }

  private Predicate[] scope(CriteriaBuilder cb, Root<AgencyCaseSharingChange> change,
      Root<Agency> agency, AgencyCaseSharingChangeFilter filter) {
    // Agency ids can be handed out again after a purge, and the log outlives the agency. A row
    // therefore belongs to an agency only if the id, the recorded tenant and the agency's lifetime
    // all match; otherwise a reused id would show another centre's (or tenant's) history under the
    // new centre's name.
    var join = cb.and(
        cb.equal(change.get("agencyId"), agency.get("id")),
        cb.or(
            cb.equal(change.get("tenantId"), agency.get("tenantId")),
            cb.and(cb.isNull(change.get("tenantId")), cb.isNull(agency.get("tenantId")))),
        cb.or(
            cb.isNull(agency.get("createDate")),
            cb.greaterThanOrEqualTo(
                change.<LocalDateTime>get("changedAt"), agency.<LocalDateTime>get("createDate"))));
    var callerScope = agencyAdminSearchService.callerScopePredicate(cb, agency);
    // ORISO-Admin#1368: the filters below are ANDed with the caller scope, so they can only
    // narrow it. A foreign agency or tenant therefore yields an empty page, not an error.
    List<Predicate> predicates = new ArrayList<>(List.of(join, callerScope));
    if (filter.agencyId() != null) {
      predicates.add(cb.equal(change.get("agencyId"), filter.agencyId()));
    }
    if (filter.tenantId() != null) {
      predicates.add(cb.equal(change.get("tenantId"), filter.tenantId()));
    }
    if (filter.fromUtc() != null) {
      predicates.add(
          cb.greaterThanOrEqualTo(change.<LocalDateTime>get("changedAt"), filter.fromUtc()));
    }
    if (filter.toUtcExclusive() != null) {
      predicates.add(
          cb.lessThan(change.<LocalDateTime>get("changedAt"), filter.toUtcExclusive()));
    }
    if (!filter.sources().isEmpty()) {
      predicates.add(change.get("source").in(filter.sources()));
    }
    return predicates.toArray(Predicate[]::new);
  }

  /**
   * Träger names for the tenants on this page, in one TenantService batch call. Best effort: if
   * TenantService fails, every name is null and the log is still served.
   */
  private Map<Long, String> tenantNames(List<Tuple> rows) {
    var tenantIds = rows.stream()
        .map(row -> row.get("change", AgencyCaseSharingChange.class).getTenantId())
        .filter(Objects::nonNull)
        .distinct()
        .toList();
    if (tenantIds.isEmpty()) {
      return Map.of();
    }
    try {
      Map<Long, String> names = new HashMap<>();
      tenantService.getRestrictedTenantDataByTenantIds(tenantIds).stream()
          .filter(tenant -> tenant != null && tenant.getId() != null && tenant.getName() != null)
          // Only the tenants that were asked for, whatever the owner returns.
          .filter(tenant -> tenantIds.contains(tenant.getId()))
          .forEach(tenant -> names.put(tenant.getId(), tenant.getName()));
      return names;
    } catch (RuntimeException e) {
      log.warn("Tenant names unavailable for the case sharing log: {}",
          e.getClass().getSimpleName());
      return Map.of();
    }
  }

  /**
   * Who acted. New rows carry their kind. Older rows are classified from what they hold: a task
   * account's legacy name starts with {@code service:}, the technical account is recognised by its
   * configured subject, any other user id is a person, and a row without actor data is unknown.
   * The legacy name is only inspected here, never served.
   */
  static AgencyCaseSharingChangeActorKind actorKind(
      AgencyCaseSharingChange change, java.util.function.Predicate<String> isTechnicalSubject) {
    if (change.getChangedByKind() != null) {
      return change.getChangedByKind();
    }
    var legacyName = change.getChangedByName();
    var userId = change.getChangedByUserId();
    if (legacyName != null && legacyName.startsWith("service:")
        || userId != null && isTechnicalSubject.test(userId)) {
      return AgencyCaseSharingChangeActorKind.SYSTEM;
    }
    return userId == null || userId.isBlank()
        ? AgencyCaseSharingChangeActorKind.UNKNOWN
        : AgencyCaseSharingChangeActorKind.PERSON;
  }

  private AgencyCaseSharingChangeDTO toDto(Tuple row, Map<Long, String> tenantNames) {
    var change = row.get("change", AgencyCaseSharingChange.class);
    return new AgencyCaseSharingChangeDTO()
        .id(change.getId())
        .agencyId(change.getAgencyId())
        .agencyName(row.get("agencyName", String.class))
        .tenantId(change.getTenantId())
        .tenantName(change.getTenantId() == null ? null : tenantNames.get(change.getTenantId()))
        .changedAt(formatUtc(change.getChangedAt()))
        // ORISO-Admin#1368: only the display name. The legacy changed_by_name column holds the
        // login of rows written before display names were recorded and is never served.
        .changedBy(change.getChangedByDisplayName())
        .changedByKind(de.caritas.cob.agencyservice.api.model.AgencyCaseSharingChangeActorKind
            .fromValue(actorKind(change, technicalServiceIdentity::isSubject).name()))
        .previousModel(modelOrNull(change.getPreviousModel()))
        .newModel(modelOrNull(change.getNewModel()))
        .source(SourceEnum.fromValue(change.getSource().name()));
  }

  static String formatUtc(LocalDateTime utc) {
    return utc.atOffset(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS).format(CHANGED_AT);
  }

  private static AgencyCaseSharingMode modelOrNull(String value) {
    return value == null ? null : AgencyCaseSharingMode.fromValue(value);
  }
}
