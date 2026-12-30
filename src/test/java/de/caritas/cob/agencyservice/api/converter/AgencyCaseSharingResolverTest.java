package de.caritas.cob.agencyservice.api.converter;

import static de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.CASE_HANDOVER;
import static de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.NONE;
import static de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.TEAM_COUNSELLING;
import static org.assertj.core.api.Assertions.assertThat;

import de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode;
import de.caritas.cob.agencyservice.api.model.AgencyCaseSharingPolicy;
import de.caritas.cob.agencyservice.api.model.Settings;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.BooleanPermissionPolicy;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.CaseSharingMode;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.CaseSharingModePermissionPolicy;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.CaseSharingPolicies;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.PermissionPolicyMode;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.RestrictedTenantDTO;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** ORISO-TenantService#374: one case sharing mode per counselling centre. */
class AgencyCaseSharingResolverTest {

  @Test
  void requirementOfTheTraeger_winsOverTheCentresOwnChoice() {
    var tenant = tenant(CaseSharingMode.NONE, PermissionPolicyMode.ENFORCED);

    var resolved = resolve(own(TEAM_COUNSELLING), tenant);

    assertThat(resolved.getValue()).isEqualTo(NONE);
    assertThat(resolved.getMode()).isEqualTo(AgencyCaseSharingPolicy.ModeEnum.ENFORCED);
    assertThat(resolved.getInherited()).isTrue();
  }

  @Test
  void ownChoice_appliesWhileTheTraegerOnlySuggests() {
    var tenant = tenant(CaseSharingMode.CASE_HANDOVER, PermissionPolicyMode.SUGGESTED);

    var resolved = resolve(own(TEAM_COUNSELLING), tenant);

    assertThat(resolved.getValue()).isEqualTo(TEAM_COUNSELLING);
    assertThat(resolved.getInherited()).isFalse();
    assertThat(AgencyCaseSharingResolver.isTeamCounselling(resolved)).isTrue();
  }

  @Test
  void centreWithoutOwnChoiceUnderCaseHandover_hasCaseHandover() {
    var tenant = tenant(CaseSharingMode.CASE_HANDOVER, PermissionPolicyMode.SUGGESTED);

    var resolved = resolve(new Settings(), tenant);

    assertThat(resolved.getValue()).isEqualTo(CASE_HANDOVER);
    assertThat(AgencyCaseSharingResolver.isTeamCounselling(resolved)).isFalse();
  }

  /** Product decision of 2026-12-24. */
  @Test
  void centreWithoutOwnChoiceWithoutCaseHandover_hasNoCaseSharing() {
    var tenant = tenant(CaseSharingMode.NONE, PermissionPolicyMode.SUGGESTED);

    var resolved = resolve(new Settings(), tenant);

    assertThat(resolved.getValue()).isEqualTo(NONE);
    assertThat(resolved.getInherited()).isTrue();
    assertThat(AgencyCaseSharingResolver.isTeamCounselling(resolved)).isFalse();
  }

  @Test
  void centreWithoutOwnChoiceWithoutCaseHandover_hasNoCaseSharing_withAnOlderTenantServiceToo() {
    var tenant =
        new RestrictedTenantDTO(
            Map.of(
                "caseHandoverEnabled",
                new BooleanPermissionPolicy().value(false).mode(PermissionPolicyMode.SUGGESTED)),
            null,
            null);

    assertThat(resolve(null, tenant).getValue()).isEqualTo(NONE);
  }

  /** Product decision of 2026-12-24: the Traeger always wins, even when its choice is no requirement. */
  @ParameterizedTest
  @EnumSource(AgencyCaseSharingMode.class)
  void centreWithAnOwnChoice_hasNoCaseSharing_whenItsTraegerHasNone(AgencyCaseSharingMode ownMode) {
    var tenant = tenant(CaseSharingMode.NONE, PermissionPolicyMode.SUGGESTED);

    var resolved = resolve(own(ownMode), tenant);

    assertThat(resolved.getValue()).isEqualTo(NONE);
    // served as a requirement from above, so the Admin locks the centre's choice
    assertThat(resolved.getMode()).isEqualTo(AgencyCaseSharingPolicy.ModeEnum.ENFORCED);
    assertThat(resolved.getInherited()).isTrue();
  }

  @Test
  void centreWithAnOwnChoice_hasNoCaseSharing_withAnOlderTenantServiceToo() {
    var tenant =
        new RestrictedTenantDTO(
            Map.of(
                "caseHandoverEnabled",
                new BooleanPermissionPolicy().value(false).mode(PermissionPolicyMode.SUGGESTED)),
            null,
            null);

    assertThat(resolve(own(TEAM_COUNSELLING), tenant).getValue()).isEqualTo(NONE);
  }

  @Test
  void conflictingRequirement_forEveryChoiceUnderATraegerWithoutCaseSharing() {
    var none = tenant(CaseSharingMode.NONE, PermissionPolicyMode.SUGGESTED);

    assertThat(AgencyCaseSharingResolver.conflictingRequirement(none, TEAM_COUNSELLING))
        .isEqualTo(NONE);
    assertThat(AgencyCaseSharingResolver.conflictingRequirement(none, CASE_HANDOVER))
        .isEqualTo(NONE);
    assertThat(AgencyCaseSharingResolver.conflictingRequirement(none, NONE)).isNull();
  }

  @Test
  void centreFollowsATraegerThatSuggestsTeamCounselling() {
    var tenant = tenant(CaseSharingMode.TEAM_COUNSELLING, PermissionPolicyMode.SUGGESTED);

    assertThat(resolve(null, tenant).getValue()).isEqualTo(TEAM_COUNSELLING);
  }

  @Test
  void olderTenantService_readsCaseHandoverEnabled() {
    var tenant =
        new RestrictedTenantDTO(
            Map.of(
                "caseHandoverEnabled",
                new BooleanPermissionPolicy().value(false).mode(PermissionPolicyMode.ENFORCED)),
            null,
            null);

    var resolved = resolve(own(CASE_HANDOVER), tenant);

    assertThat(resolved.getValue()).isEqualTo(NONE);
    assertThat(resolved.getMode()).isEqualTo(AgencyCaseSharingPolicy.ModeEnum.ENFORCED);
  }

  @Test
  void noTenantData_suggestsCaseHandover() {
    assertThat(resolve(null, null).getValue()).isEqualTo(CASE_HANDOVER);
  }

  @Test
  void conflictingRequirement_onlyForADifferentEnforcedValue() {
    var enforced = tenant(CaseSharingMode.TEAM_COUNSELLING, PermissionPolicyMode.ENFORCED);
    var suggested = tenant(CaseSharingMode.TEAM_COUNSELLING, PermissionPolicyMode.SUGGESTED);

    assertThat(AgencyCaseSharingResolver.conflictingRequirement(enforced, NONE))
        .isEqualTo(TEAM_COUNSELLING);
    assertThat(AgencyCaseSharingResolver.conflictingRequirement(enforced, TEAM_COUNSELLING))
        .isNull();
    assertThat(AgencyCaseSharingResolver.conflictingRequirement(suggested, NONE)).isNull();
  }

  private static AgencyCaseSharingPolicy resolve(Settings own, RestrictedTenantDTO tenant) {
    return AgencyCaseSharingResolver.resolve(own, tenant);
  }

  private static Settings own(AgencyCaseSharingMode mode) {
    return new Settings().caseSharingMode(mode);
  }

  private static RestrictedTenantDTO tenant(CaseSharingMode value, PermissionPolicyMode mode) {
    return new RestrictedTenantDTO(
            Map.of(
                "caseHandoverEnabled",
                new BooleanPermissionPolicy()
                    .value(value == CaseSharingMode.CASE_HANDOVER)
                    .mode(mode)),
            null,
            new CaseSharingPolicies().mode(new CaseSharingModePermissionPolicy().value(value).mode(mode)))
        .id(8L);
  }
}
