package de.caritas.cob.agencyservice.api.converter;

import de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode;
import de.caritas.cob.agencyservice.api.model.AgencyCaseSharingPolicy;
import de.caritas.cob.agencyservice.api.model.Settings;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.BooleanPermissionPolicy;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.CaseSharingModePermissionPolicy;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.PermissionPolicyMode;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.RestrictedTenantDTO;

/**
 * Effective case sharing mode of one counselling centre (ORISO-TenantService#374): case handover,
 * team counselling or neither, never two at once.
 *
 * <ol>
 *   <li>A requirement (ENFORCED) of the Traeger or platform always wins.
 *   <li>A Traeger without case sharing (case handover off) always wins too, whether or not it made
 *       that a requirement. It is served as a requirement, so no centre can choose otherwise.
 *   <li>Otherwise the centre's own {@code caseSharingMode}.
 *   <li>Otherwise the Traeger's or platform's choice.
 * </ol>
 *
 * <p>The old {@code teamAgency} flag is no choice. Under a Traeger with case handover such a centre
 * has case handover (product decision, 2026-11-24), under one without it has no case sharing: only
 * one counsellor sees the case (product decision, 2026-12-24). Team counselling has to be chosen,
 * and a centre can only choose it while its Traeger shares cases at all.
 */
public final class AgencyCaseSharingResolver {

  static final String CASE_HANDOVER_KEY = "caseHandoverEnabled";

  private AgencyCaseSharingResolver() {}

  public static AgencyCaseSharingPolicy resolve(Settings own, RestrictedTenantDTO tenant) {
    Parent parent = parentOf(tenant);
    if (parent.enforced()) {
      return policy(parent.mode(), true, true);
    }
    AgencyCaseSharingMode ownMode = own == null ? null : own.getCaseSharingMode();
    if (ownMode != null) {
      return policy(ownMode, false, false);
    }
    return policy(parent.mode(), false, true);
  }

  /** Writes the effective mode into {@code settings} and returns it. */
  public static AgencyCaseSharingPolicy applyTo(Settings settings, RestrictedTenantDTO tenant) {
    var resolved = resolve(settings, tenant);
    if (settings != null) {
      settings.setCaseSharing(resolved);
    }
    return resolved;
  }

  /** Whether new sessions and counsellor assignments of this centre are team ones. */
  public static boolean isTeamCounselling(AgencyCaseSharingPolicy policy) {
    return policy != null && policy.getValue() == AgencyCaseSharingMode.TEAM_COUNSELLING;
  }

  /** The Traeger's requirement, when it differs from {@code requested}; null otherwise. */
  public static AgencyCaseSharingMode conflictingRequirement(
      RestrictedTenantDTO tenant, AgencyCaseSharingMode requested) {
    Parent parent = parentOf(tenant);
    return parent.enforced() && parent.mode() != requested ? parent.mode() : null;
  }

  /** The level above the centre; {@code enforced} when the centre has no choice of its own. */
  private record Parent(AgencyCaseSharingMode mode, boolean enforced) {

    static Parent of(AgencyCaseSharingMode mode, PermissionPolicyMode policyMode) {
      return new Parent(
          mode, policyMode == PermissionPolicyMode.ENFORCED || mode == AgencyCaseSharingMode.NONE);
    }
  }

  private static Parent parentOf(RestrictedTenantDTO tenant) {
    CaseSharingModePermissionPolicy typed =
        tenant == null || tenant.getCaseSharing() == null ? null : tenant.getCaseSharing().getMode();
    if (typed != null && typed.getValue() != null && typed.getMode() != null) {
      return Parent.of(
          AgencyCaseSharingMode.fromValue(typed.getValue().getValue()), typed.getMode());
    }
    // A TenantService before #374 serves only caseHandoverEnabled.
    BooleanPermissionPolicy legacy =
        tenant == null || tenant.getPermissionPolicies() == null
            ? null
            : tenant.getPermissionPolicies().get(CASE_HANDOVER_KEY);
    if (legacy != null && legacy.getValue() != null && legacy.getMode() != null) {
      return Parent.of(
          Boolean.TRUE.equals(legacy.getValue())
              ? AgencyCaseSharingMode.CASE_HANDOVER
              : AgencyCaseSharingMode.NONE,
          legacy.getMode());
    }
    return new Parent(AgencyCaseSharingMode.CASE_HANDOVER, false);
  }

  private static AgencyCaseSharingPolicy policy(
      AgencyCaseSharingMode value, boolean enforced, boolean inherited) {
    return new AgencyCaseSharingPolicy()
        .value(value)
        .mode(
            enforced
                ? AgencyCaseSharingPolicy.ModeEnum.ENFORCED
                : AgencyCaseSharingPolicy.ModeEnum.SUGGESTED)
        .inherited(inherited);
  }
}
