package de.caritas.cob.agencyservice.api.admin.service.casesharing;

import static de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.CASE_HANDOVER;
import static de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.NONE;
import static de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.TEAM_COUNSELLING;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.caritas.cob.agencyservice.api.admin.service.agency.AgencySettingsService;
import de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode;
import de.caritas.cob.agencyservice.api.model.Settings;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyRepository;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyRepository.CaseSharingInput;
import de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingState;
import de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingStateRepository;
import de.caritas.cob.agencyservice.api.service.TenantService;
import de.caritas.cob.agencyservice.api.tenant.TenantContextProvider;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.CaseSharingMode;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.CaseSharingModePermissionPolicy;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.CaseSharingPolicies;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.PermissionPolicyMode;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.RestrictedTenantDTO;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionOperations;

/**
 * ORISO-UserService#2056: a rule change of the Träger or platform reaches the case sharing log.
 */
@ExtendWith(MockitoExtension.class)
class AgencyCaseSharingParentRuleLogTest {

  private static final long AGENCY_ID = 7L;
  private static final long TENANT_ID = 3L;

  @Mock AgencyRepository agencies;
  @Mock AgencyCaseSharingStateRepository states;
  @Mock AgencyCaseSharingChangeRecorder recorder;
  @Mock AgencySettingsService settings;
  @Mock TenantService tenantService;
  @Mock TenantContextProvider tenantContextProvider;

  AgencyCaseSharingParentRuleLog job;

  @BeforeEach
  void setUp() {
    job =
        new AgencyCaseSharingParentRuleLog(
            agencies,
            states,
            recorder,
            settings,
            tenantService,
            tenantContextProvider,
            TransactionOperations.withoutTransaction());
    lenient().when(states.findAll()).thenReturn(List.of());
    lenient().when(states.findLockedById(anyLong())).thenReturn(Optional.empty());
  }

  @Test
  void oneRow_When_TheTraegersRuleMovedACentreWithoutAnOwnMode() {
    centre(null, false);
    seen(CASE_HANDOVER);
    traeger(CaseSharingMode.TEAM_COUNSELLING, PermissionPolicyMode.SUGGESTED);

    job.run();

    verify(recorder).recordParentPolicyChange(AGENCY_ID, TENANT_ID, CASE_HANDOVER, TEAM_COUNSELLING);
  }

  @Test
  void oneRow_When_ARequirementOverridesTheCentresOwnMode() {
    centre(NONE, false);
    seen(NONE);
    traeger(CaseSharingMode.CASE_HANDOVER, PermissionPolicyMode.ENFORCED);

    job.run();

    verify(recorder).recordParentPolicyChange(AGENCY_ID, TENANT_ID, NONE, CASE_HANDOVER);
  }

  @Test
  void oneRow_When_ALiftedRequirementLetsTheCentreFallBackToItsOwnMode() {
    centre(NONE, false);
    seen(CASE_HANDOVER);
    traeger(CaseSharingMode.CASE_HANDOVER, PermissionPolicyMode.SUGGESTED);

    job.run();

    verify(recorder).recordParentPolicyChange(AGENCY_ID, TENANT_ID, CASE_HANDOVER, NONE);
  }

  @Test
  void noRowAndNoLock_When_TheModelIsTheOneLastSeen() {
    centre(null, false);
    seen(CASE_HANDOVER);
    traeger(CaseSharingMode.CASE_HANDOVER, PermissionPolicyMode.SUGGESTED);

    job.run();

    verifyNoInteractions(recorder);
    verify(agencies, never()).findLockedById(any());
  }

  @Test
  void noRow_When_ASuggestedRuleChangesButTheCentreHasItsOwnMode() {
    centre(NONE, false);
    seen(NONE);
    traeger(CaseSharingMode.TEAM_COUNSELLING, PermissionPolicyMode.SUGGESTED);

    job.run();

    verifyNoInteractions(recorder);
  }

  /** Nothing is known to have changed for a centre that is seen for the first time. */
  @Test
  void onlyRemembersTheModel_When_TheCentreIsSeenForTheFirstTime() {
    centre(null, false);
    traeger(CaseSharingMode.NONE, PermissionPolicyMode.SUGGESTED);

    job.run();

    verify(states).remember(AGENCY_ID, NONE);
    verifyNoInteractions(recorder);
  }

  /** A stored model this version does not know must not stop the run for every centre. */
  @Test
  void treatsTheCentreAsNew_When_ItsStoredModelIsUnreadable() {
    centre(null, false);
    var unreadable = org.mockito.Mockito.mock(AgencyCaseSharingState.class);
    when(unreadable.getAgencyId()).thenReturn(AGENCY_ID);
    when(unreadable.getMode()).thenReturn(null);
    when(states.findAll()).thenReturn(List.of(unreadable));
    when(states.findLockedById(AGENCY_ID)).thenReturn(Optional.of(unreadable));
    traeger(CaseSharingMode.NONE, PermissionPolicyMode.SUGGESTED);

    job.run();

    verify(states).remember(AGENCY_ID, NONE);
    verifyNoInteractions(recorder);
  }

  /** The centre's own change wrote its row and the remembered model while this run was reading. */
  @Test
  void noSecondRow_When_TheCentresOwnChangeIsAlreadyLogged() {
    centre(null, false);
    when(states.findAll())
        .thenReturn(List.of(new AgencyCaseSharingState(AGENCY_ID, CASE_HANDOVER)));
    when(states.findLockedById(AGENCY_ID))
        .thenReturn(Optional.of(new AgencyCaseSharingState(AGENCY_ID, TEAM_COUNSELLING)));
    traeger(CaseSharingMode.TEAM_COUNSELLING, PermissionPolicyMode.SUGGESTED);

    job.run();

    verifyNoInteractions(recorder);
    verify(states, never()).remember(any(), any());
  }

  /** Resolving without the Träger would report changes that did not happen. */
  @Test
  void leavesTheCentreAlone_When_ItsTraegerCannotBeRead() {
    centre(NONE, false);
    seen(CASE_HANDOVER);
    when(tenantService.getRestrictedTenantDataByTenantIds(any()))
        .thenThrow(new IllegalStateException("TenantService unavailable"));

    job.run();

    verifyNoInteractions(recorder);
    verify(agencies, never()).findLockedById(any());
    verify(states, never()).remember(any(), any());
  }

  @Test
  void leavesTheCentreAlone_When_ItsTraegerIsMissingFromTheAnswer() {
    centre(NONE, false);
    seen(CASE_HANDOVER);
    when(tenantService.getRestrictedTenantDataByTenantIds(any())).thenReturn(List.of());

    job.run();

    verifyNoInteractions(recorder);
  }

  @Test
  void aFailingCentreDoesNotStopTheOthers() {
    var broken = input(8L, "{broken", false);
    var fine = input(AGENCY_ID, "own:none", false);
    when(agencies.findCaseSharingInputs()).thenReturn(List.of(broken, fine));
    when(settings.toSettings("{broken")).thenThrow(new IllegalArgumentException("unreadable"));
    when(settings.toSettings("own:none")).thenReturn(new Settings().caseSharingMode(NONE));
    locked(AGENCY_ID, "own:none", false);
    seen(CASE_HANDOVER);
    traeger(CaseSharingMode.CASE_HANDOVER, PermissionPolicyMode.SUGGESTED);

    job.run();

    verify(recorder).recordParentPolicyChange(AGENCY_ID, TENANT_ID, CASE_HANDOVER, NONE);
  }

  private void centre(AgencyCaseSharingMode ownMode, boolean teamAgency) {
    var json = "own:" + ownMode;
    when(agencies.findCaseSharingInputs()).thenReturn(List.of(input(AGENCY_ID, json, teamAgency)));
    lenient().when(settings.toSettings(json)).thenReturn(new Settings().caseSharingMode(ownMode));
    locked(AGENCY_ID, json, teamAgency);
  }

  private void locked(long id, String json, boolean teamAgency) {
    var agency = new Agency();
    agency.setId(id);
    agency.setTenantId(TENANT_ID);
    agency.setSettings(json);
    agency.setTeamAgency(teamAgency);
    lenient().when(agencies.findLockedById(id)).thenReturn(Optional.of(agency));
  }

  private void seen(AgencyCaseSharingMode model) {
    var state = new AgencyCaseSharingState(AGENCY_ID, model);
    when(states.findAll()).thenReturn(List.of(state));
    lenient().when(states.findLockedById(AGENCY_ID)).thenReturn(Optional.of(state));
  }

  private void traeger(CaseSharingMode value, PermissionPolicyMode mode) {
    var tenant =
        new RestrictedTenantDTO(
                java.util.Map.of(),
                null,
                new CaseSharingPolicies()
                    .mode(new CaseSharingModePermissionPolicy().value(value).mode(mode)))
            .id(TENANT_ID);
    when(tenantService.getRestrictedTenantDataByTenantIds(List.of(TENANT_ID)))
        .thenReturn(List.of(tenant));
  }

  private static CaseSharingInput input(long id, String json, boolean teamAgency) {
    return new CaseSharingInput() {
      @Override
      public Long getId() {
        return id;
      }

      @Override
      public Long getTenantId() {
        return TENANT_ID;
      }

      @Override
      public String getSettings() {
        return json;
      }

      @Override
      public boolean isTeamAgency() {
        return teamAgency;
      }
    };
  }
}
