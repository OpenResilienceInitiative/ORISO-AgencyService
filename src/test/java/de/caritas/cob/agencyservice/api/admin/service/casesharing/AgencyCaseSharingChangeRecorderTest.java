package de.caritas.cob.agencyservice.api.admin.service.casesharing;

import static de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.CASE_HANDOVER;
import static de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.NONE;
import static de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.TEAM_COUNSELLING;
import static de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeSource.AGENCY_CREATED;
import static de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeSource.AGENCY_SETTINGS;
import static de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeSource.AGENCY_TYPE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChange;
import de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeActorKind;
import de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeRepository;
import de.caritas.cob.agencyservice.api.service.TenantService;
import de.caritas.cob.agencyservice.api.util.AuthenticatedUser;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.CaseSharingMode;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.CaseSharingModePermissionPolicy;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.CaseSharingPolicies;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.PermissionPolicyMode;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.RestrictedTenantDTO;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.RestClientException;

/** ORISO-Frontend#2494: when a change of the effective case sharing model is logged. */
@ExtendWith(MockitoExtension.class)
class AgencyCaseSharingChangeRecorderTest {

  private static final long AGENCY_ID = 7L;
  private static final long TENANT_ID = 3L;

  @Mock AgencyCaseSharingChangeRepository repository;
  @Mock de.caritas.cob.agencyservice.api.repository.casesharingchange
      .AgencyCaseSharingStateRepository states;
  @Mock TenantService tenantService;
  @Mock AuthenticatedUser authenticatedUser;
  @InjectMocks AgencyCaseSharingChangeRecorder recorder;

  @BeforeEach
  void actor() {
    lenient().when(authenticatedUser.getUserId()).thenReturn("user-1");
    lenient().when(authenticatedUser.getUsername()).thenReturn("tenant-admin");
    lenient().when(authenticatedUser.getDisplayName()).thenReturn("Erika Musterfrau");
  }

  @Test
  void noRowAndNoTenantCall_When_NeitherOwnModeNorTeamAgencyChanged() {
    recorder.recordIfEffectiveModelChanged(
        AGENCY_ID, TENANT_ID, NONE, true, NONE, true, AGENCY_SETTINGS);

    verifyNoInteractions(tenantService, repository);
  }

  @Test
  void oneRowWithPreviousAndNewModel_When_OwnModeChangesTheEffectiveModel() {
    when(tenantService.getRestrictedTenantDataForPermissionPolicies(TENANT_ID))
        .thenReturn(tenant(CaseSharingMode.CASE_HANDOVER, PermissionPolicyMode.SUGGESTED));
    final var before = LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1);

    recorder.recordIfEffectiveModelChanged(
        AGENCY_ID, TENANT_ID, null, false, TEAM_COUNSELLING, false, AGENCY_SETTINGS);

    var row = savedRow();
    assertThat(row.getAgencyId()).isEqualTo(AGENCY_ID);
    assertThat(row.getTenantId()).isEqualTo(TENANT_ID);
    assertThat(row.getPreviousModel()).isEqualTo("CASE_HANDOVER");
    assertThat(row.getNewModel()).isEqualTo("TEAM_COUNSELLING");
    assertThat(row.getSource()).isEqualTo(AGENCY_SETTINGS);
    assertThat(row.getChangedByUserId()).isEqualTo("user-1");
    // ORISO-Admin#1368: the display name, never the login.
    assertThat(row.getChangedByDisplayName()).isEqualTo("Erika Musterfrau");
    assertThat(row.getChangedByName()).isNull();
    assertThat(row.getChangedAt()).isAfter(before);
  }

  @Test
  void noRow_When_OwnModeChangesButEffectiveModelStaysTheSame() {
    when(tenantService.getRestrictedTenantDataForPermissionPolicies(TENANT_ID))
        .thenReturn(tenant(CaseSharingMode.CASE_HANDOVER, PermissionPolicyMode.SUGGESTED));

    // Unset own mode under a Traeger with case handover already resolves to case handover.
    recorder.recordIfEffectiveModelChanged(
        AGENCY_ID, TENANT_ID, null, false, CASE_HANDOVER, false, AGENCY_SETTINGS);

    verify(repository, never()).save(any());
  }

  @Test
  void oneRow_When_TypeChangeFlipsTheEffectiveModel() {
    when(tenantService.getRestrictedTenantDataForPermissionPolicies(TENANT_ID))
        .thenReturn(tenant(CaseSharingMode.NONE, PermissionPolicyMode.SUGGESTED));

    recorder.recordIfEffectiveModelChanged(
        AGENCY_ID, TENANT_ID, null, false, null, true, AGENCY_TYPE);

    var row = savedRow();
    assertThat(row.getPreviousModel()).isEqualTo("NONE");
    assertThat(row.getNewModel()).isEqualTo("TEAM_COUNSELLING");
    assertThat(row.getSource()).isEqualTo(AGENCY_TYPE);
  }

  @Test
  void noRow_When_TypeChangeIsHiddenByTheCentresOwnMode() {
    when(tenantService.getRestrictedTenantDataForPermissionPolicies(TENANT_ID))
        .thenReturn(tenant(CaseSharingMode.NONE, PermissionPolicyMode.SUGGESTED));

    recorder.recordIfEffectiveModelChanged(
        AGENCY_ID, TENANT_ID, NONE, false, NONE, true, AGENCY_TYPE);

    verify(repository, never()).save(any());
  }

  @Test
  void noRow_When_TraegerEnforcesTheModelAndOnlyTheOwnModeChanges() {
    when(tenantService.getRestrictedTenantDataForPermissionPolicies(TENANT_ID))
        .thenReturn(tenant(CaseSharingMode.CASE_HANDOVER, PermissionPolicyMode.ENFORCED));

    recorder.recordIfEffectiveModelChanged(
        AGENCY_ID, TENANT_ID, CASE_HANDOVER, false, TEAM_COUNSELLING, false, AGENCY_SETTINGS);

    verify(repository, never()).save(any());
  }

  @Test
  void rowDerivedWithoutTenant_When_TenantDataFails() {
    when(tenantService.getRestrictedTenantDataForPermissionPolicies(TENANT_ID))
        .thenThrow(new RestClientException("TenantService down"));

    recorder.recordIfEffectiveModelChanged(
        AGENCY_ID, TENANT_ID, CASE_HANDOVER, false, NONE, false, AGENCY_SETTINGS);

    var row = savedRow();
    assertThat(row.getPreviousModel()).isEqualTo("CASE_HANDOVER");
    assertThat(row.getNewModel()).isEqualTo("NONE");
  }

  @Test
  void rowDerivedWithoutTenant_When_TenantDataIsMissing() {
    when(tenantService.getRestrictedTenantDataForPermissionPolicies(TENANT_ID)).thenReturn(null);

    recorder.recordIfEffectiveModelChanged(
        AGENCY_ID, TENANT_ID, null, true, NONE, true, AGENCY_SETTINGS);

    var row = savedRow();
    assertThat(row.getPreviousModel()).isEqualTo("CASE_HANDOVER");
    assertThat(row.getNewModel()).isEqualTo("NONE");
  }

  @Test
  void noRow_When_TenantDataFailsAndOnlyTeamAgencyChanged() {
    // Without tenant data the resolver assumes a Traeger with case handover, under which
    // teamAgency does not count; the documented fallback therefore records no type change.
    when(tenantService.getRestrictedTenantDataForPermissionPolicies(TENANT_ID))
        .thenThrow(new RestClientException("TenantService down"));

    recorder.recordIfEffectiveModelChanged(
        AGENCY_ID, TENANT_ID, null, false, null, true, AGENCY_TYPE);

    verify(repository, never()).save(any());
  }

  @Test
  void rowWithoutActor_When_NoAuthenticatedRequest() {
    when(tenantService.getRestrictedTenantDataForPermissionPolicies(TENANT_ID)).thenReturn(null);
    when(authenticatedUser.getUserId()).thenThrow(new IllegalStateException("no request scope"));
    when(authenticatedUser.getDisplayName())
        .thenThrow(new IllegalStateException("no request scope"));

    recorder.recordIfEffectiveModelChanged(
        AGENCY_ID, TENANT_ID, CASE_HANDOVER, false, NONE, false, AGENCY_SETTINGS);

    var row = savedRow();
    assertThat(row.getChangedByUserId()).isNull();
    assertThat(row.getChangedByName()).isNull();
    assertThat(row.getChangedByDisplayName()).isNull();
    // No request: a background job, i.e. the system.
    assertThat(row.getChangedByKind()).isEqualTo(AgencyCaseSharingChangeActorKind.SYSTEM);
  }

  @Test
  void systemKind_When_ATechnicalOrTaskAccountActs() {
    when(tenantService.getRestrictedTenantDataForPermissionPolicies(TENANT_ID)).thenReturn(null);
    when(authenticatedUser.isServiceAccount()).thenReturn(true);
    when(authenticatedUser.getUserId()).thenReturn("technical-subject");
    when(authenticatedUser.getDisplayName()).thenReturn(null);

    recorder.recordCreation(AGENCY_ID, TENANT_ID, NONE, false);

    var row = savedRow();
    assertThat(row.getChangedByKind()).isEqualTo(AgencyCaseSharingChangeActorKind.SYSTEM);
    assertThat(row.getChangedByUserId()).isEqualTo("technical-subject");
    assertThat(row.getChangedByDisplayName()).isNull();
  }

  @Test
  void unknownKind_When_AHumanTokenCarriesNoUserId() {
    when(tenantService.getRestrictedTenantDataForPermissionPolicies(TENANT_ID)).thenReturn(null);
    when(authenticatedUser.getUserId()).thenReturn(" ");

    recorder.recordCreation(AGENCY_ID, TENANT_ID, NONE, false);

    var row = savedRow();
    assertThat(row.getChangedByKind()).isEqualTo(AgencyCaseSharingChangeActorKind.UNKNOWN);
    assertThat(row.getChangedByUserId()).isNull();
  }

  @Test
  void rowWithoutDisplayName_When_TheActorHasNoName_NeverTheLogin() {
    when(tenantService.getRestrictedTenantDataForPermissionPolicies(TENANT_ID)).thenReturn(null);
    when(authenticatedUser.getDisplayName()).thenReturn(null);

    recorder.recordIfEffectiveModelChanged(
        AGENCY_ID, TENANT_ID, CASE_HANDOVER, false, NONE, false, AGENCY_SETTINGS);

    var row = savedRow();
    assertThat(row.getChangedByUserId()).isEqualTo("user-1");
    assertThat(row.getChangedByDisplayName()).isNull();
    assertThat(row.getChangedByName()).isNull();
    // A person without a name is still a person, not the system.
    assertThat(row.getChangedByKind()).isEqualTo(AgencyCaseSharingChangeActorKind.PERSON);
  }

  @Test
  void creationRow_Should_HoldTheEffectiveStartModelWithoutPreviousModel() {
    when(tenantService.getRestrictedTenantDataForPermissionPolicies(TENANT_ID))
        .thenReturn(tenant(CaseSharingMode.NONE, PermissionPolicyMode.SUGGESTED));

    recorder.recordCreation(AGENCY_ID, TENANT_ID, null, true);

    var row = savedRow();
    assertThat(row.getAgencyId()).isEqualTo(AGENCY_ID);
    assertThat(row.getTenantId()).isEqualTo(TENANT_ID);
    assertThat(row.getPreviousModel()).isNull();
    assertThat(row.getNewModel()).isEqualTo("TEAM_COUNSELLING");
    assertThat(row.getSource()).isEqualTo(AGENCY_CREATED);
    assertThat(row.getChangedByDisplayName()).isEqualTo("Erika Musterfrau");
    assertThat(row.getChangedByName()).isNull();
  }

  @Test
  void creationRow_Should_FollowTheTraegerRequirement() {
    when(tenantService.getRestrictedTenantDataForPermissionPolicies(TENANT_ID))
        .thenReturn(tenant(CaseSharingMode.CASE_HANDOVER, PermissionPolicyMode.ENFORCED));

    recorder.recordCreation(AGENCY_ID, TENANT_ID, TEAM_COUNSELLING, true);

    assertThat(savedRow().getNewModel()).isEqualTo("CASE_HANDOVER");
  }

  @Test
  void creationRow_Should_StillBeWritten_When_TenantDataFails() {
    when(tenantService.getRestrictedTenantDataForPermissionPolicies(TENANT_ID))
        .thenThrow(new RestClientException("TenantService down"));

    recorder.recordCreation(AGENCY_ID, TENANT_ID, NONE, false);

    var row = savedRow();
    assertThat(row.getPreviousModel()).isNull();
    assertThat(row.getNewModel()).isEqualTo("NONE");
    assertThat(row.getSource()).isEqualTo(AGENCY_CREATED);
  }

  private AgencyCaseSharingChange savedRow() {
    var captor = ArgumentCaptor.forClass(AgencyCaseSharingChange.class);
    verify(repository).save(captor.capture());
    return captor.getValue();
  }

  private static RestrictedTenantDTO tenant(CaseSharingMode value, PermissionPolicyMode mode) {
    return new RestrictedTenantDTO(
            Map.of(),
            null,
            new CaseSharingPolicies()
                .mode(new CaseSharingModePermissionPolicy().value(value).mode(mode)))
        .id(TENANT_ID);
  }

  /** ORISO-UserService#2056: the row of a change that came from the Träger or platform. */
  @Test
  void parentPolicyRow_Should_NameTheSystemAndTheModels() {
    when(authenticatedUser.getUserId()).thenThrow(new IllegalStateException("no request"));
    lenient()
        .when(authenticatedUser.isServiceAccount())
        .thenThrow(new IllegalStateException("no request"));

    recorder.recordParentPolicyChange(AGENCY_ID, TENANT_ID, CASE_HANDOVER, TEAM_COUNSELLING);

    var captor = ArgumentCaptor.forClass(AgencyCaseSharingChange.class);
    verify(repository).save(captor.capture());
    assertThat(captor.getValue().getSource())
        .isEqualTo(
            de.caritas.cob.agencyservice.api.repository.casesharingchange
                .AgencyCaseSharingChangeSource.PARENT_POLICY);
    assertThat(captor.getValue().getPreviousModel()).isEqualTo("CASE_HANDOVER");
    assertThat(captor.getValue().getNewModel()).isEqualTo("TEAM_COUNSELLING");
    assertThat(captor.getValue().getChangedByUserId()).isNull();
    assertThat(captor.getValue().getChangedByKind())
        .isEqualTo(
            de.caritas.cob.agencyservice.api.repository.casesharingchange
                .AgencyCaseSharingChangeActorKind.SYSTEM);
  }

  /** #2056: so the parent rule job never reports a change that is already in the log. */
  @Test
  void everyRow_Should_AlsoRememberTheCentresNewModel() {
    recorder.recordCreation(AGENCY_ID, TENANT_ID, NONE, false);

    var state =
        ArgumentCaptor.forClass(
            de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingState
                .class);
    verify(states).save(state.capture());
    assertThat(state.getValue().getAgencyId()).isEqualTo(AGENCY_ID);
    assertThat(state.getValue().getMode()).isEqualTo(NONE);
  }
}
