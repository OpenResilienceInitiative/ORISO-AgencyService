package de.caritas.cob.agencyservice.api.admin.service.casesharing;

import de.caritas.cob.agencyservice.api.admin.service.agency.AgencySettingsService;
import de.caritas.cob.agencyservice.api.converter.AgencyCaseSharingResolver;
import de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyRepository;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyRepository.CaseSharingInput;
import de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingState;
import de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingStateRepository;
import de.caritas.cob.agencyservice.api.service.TenantService;
import de.caritas.cob.agencyservice.api.tenant.TenantContext;
import de.caritas.cob.agencyservice.api.tenant.TenantContextProvider;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.RestrictedTenantDTO;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Brings rule changes of the Träger or platform into the case sharing log
 * (ORISO-UserService#2056).
 *
 * <p>Such a change is saved in TenantService and never touches a centre, so nothing here is called
 * when it happens. This job therefore compares, for every centre, the effective model resolved now
 * with the model the centre was last seen with, and writes one {@code PARENT_POLICY} row when they
 * differ.
 *
 * <ul>
 *   <li>A centre seen for the first time only gets its model remembered. Nothing is known to have
 *       changed, so no row is written.
 *   <li>A centre's own change writes its row and the remembered model in one transaction ({@link
 *       AgencyCaseSharingChangeRecorder}). The comparison is repeated under the centre's row lock
 *       before a row is written, so such a change is never reported a second time, and two
 *       replicas never write the same row twice.
 *   <li>A Träger whose data cannot be read is left out of the run. Its centres are never resolved
 *       without it: that would report changes that did not happen.
 *   <li>The row is written when the change is noticed, up to one run after it happened, and names
 *       the system as actor. A rule that is changed and changed back between two runs leaves no
 *       row. Neither does a rule change that the centre's own change follows before the next run:
 *       the centre's row then starts from the model the new rule gave it.
 * </ul>
 */
@Component
@ConditionalOnProperty(
    name = "agency.casesharing.parent-rule-log.enabled",
    havingValue = "true",
    matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class AgencyCaseSharingParentRuleLog {

  /** Named like the bean: a second, tenant-unaware bean has the same type. */
  private final @NonNull AgencyRepository agencyRepository;
  private final @NonNull AgencyCaseSharingStateRepository states;
  private final @NonNull AgencyCaseSharingChangeRecorder recorder;
  private final @NonNull AgencySettingsService settings;
  private final @NonNull TenantService tenantService;
  private final @NonNull TenantContextProvider tenantContextProvider;
  private final @NonNull TransactionOperations transaction;

  @Scheduled(
      initialDelayString = "${agency.casesharing.parent-rule-log.delay-ms:60000}",
      fixedDelayString = "${agency.casesharing.parent-rule-log.delay-ms:60000}")
  public void run() {
    TenantContext.clear();
    try {
      tenantContextProvider.setTechnicalContextIfMultiTenancyIsEnabled();
      logParentRuleChanges();
    } catch (RuntimeException failure) {
      log.warn("Case sharing log: this run was abandoned; the next one repeats it", failure);
    } finally {
      TenantContext.clear();
    }
  }

  void logParentRuleChanges() {
    var centres = agencyRepository.findCaseSharingInputs();
    if (centres.isEmpty()) {
      return;
    }
    var tenants = tenantsOf(centres);
    // HashMap: an unreadable stored model is kept as null, and that centre counts as new.
    Map<Long, AgencyCaseSharingMode> seen = new HashMap<>();
    states.findAll().forEach(state -> seen.put(state.getAgencyId(), state.getMode()));
    for (var centre : centres) {
      var tenant = tenants.get(centre.getTenantId());
      if (tenant == null) {
        continue;
      }
      try {
        if (effective(centre, tenant) != seen.get(centre.getId())) {
          transaction.executeWithoutResult(status -> recordUnderLock(centre.getId(), tenant));
        }
      } catch (RuntimeException failure) {
        log.warn(
            "Case sharing log: agency {} left to the next run ({})",
            centre.getId(),
            failure.getClass().getSimpleName());
      }
    }
  }

  /** The decision is taken again on the locked row; what was read before may be outdated. */
  private void recordUnderLock(Long agencyId, RestrictedTenantDTO tenant) {
    var locked = agencyRepository.findLockedById(agencyId).orElse(null);
    if (locked == null || locked.getDeleteDate() != null) {
      return;
    }
    var now =
        AgencyCaseSharingResolver.resolve(
                settings.toSettings(locked.getSettings()), locked.isTeamAgency(), tenant)
            .getValue();
    var before =
        states.findLockedById(agencyId).map(AgencyCaseSharingState::getMode).orElse(null);
    if (before == null) {
      states.remember(agencyId, now);
    } else if (before != now) {
      recorder.recordParentPolicyChange(agencyId, locked.getTenantId(), before, now);
    }
  }

  private AgencyCaseSharingMode effective(CaseSharingInput centre, RestrictedTenantDTO tenant) {
    return AgencyCaseSharingResolver.resolve(
            settings.toSettings(centre.getSettings()), centre.isTeamAgency(), tenant)
        .getValue();
  }

  /**
   * The Träger of the centres by id; the key null holds the single tenant of an installation
   * without Träger. A Träger that cannot be read is missing from the map.
   */
  private Map<Long, RestrictedTenantDTO> tenantsOf(List<CaseSharingInput> centres) {
    var tenants = new HashMap<Long, RestrictedTenantDTO>();
    var ids =
        centres.stream()
            .map(CaseSharingInput::getTenantId)
            .filter(Objects::nonNull)
            .filter(id -> id > 0)
            .distinct()
            .toList();
    if (!ids.isEmpty()) {
      try {
        tenants.putAll(
            tenantService.getRestrictedTenantDataByTenantIds(ids).stream()
                .filter(tenant -> tenant.getId() != null)
                .collect(Collectors.toMap(RestrictedTenantDTO::getId, Function.identity())));
      } catch (RuntimeException failure) {
        log.warn(
            "Case sharing log: Traeger data unavailable, their centres wait for the next run ({})",
            failure.getClass().getSimpleName());
      }
    }
    if (centres.stream().anyMatch(centre -> centre.getTenantId() == null)) {
      try {
        var single = tenantService.getRestrictedTenantDataForPermissionPolicies(null);
        if (single != null) {
          tenants.put(null, single);
        }
      } catch (RuntimeException failure) {
        log.debug("Case sharing log: centres without a Traeger have no rule to follow here");
      }
    }
    return tenants;
  }
}
