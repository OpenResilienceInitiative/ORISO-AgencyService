package de.caritas.cob.agencyservice.api.admin.service.legal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.caritas.cob.agencyservice.api.admin.service.UserAdminService;
import de.caritas.cob.agencyservice.api.exception.httpresponses.AgencyAccessDeniedException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.BadRequestException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.NotFoundException;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopic;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopicRepository;
import de.caritas.cob.agencyservice.api.repository.agencytopic.PublicationStatus;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalText;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalTextKind;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalTextLevel;
import de.caritas.cob.agencyservice.api.tenant.TenantContext;
import de.caritas.cob.agencyservice.api.util.AuthenticatedUser;
import de.caritas.cob.agencyservice.api.validation.InputSanitizer;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DepartmentImprintServiceTest {

  @Mock private AgencyTopicRepository agencyTopicRepository;
  @Mock private AuthenticatedUser authenticatedUser;
  @Mock private UserAdminService userAdminService;
  @Mock private LegalTextVersionService legalTextVersionService;

  private DepartmentImprintService service;

  @BeforeEach
  void setUp() {
    TenantContext.clear(); // no ThreadLocal tenant leaks into the tenant guard
    // real sanitizer so we actually verify markup stripping, not a mock
    service =
        new DepartmentImprintService(
            agencyTopicRepository,
            new LegalContentSanitizer(new InputSanitizer()),
            authenticatedUser,
            userAdminService,
            legalTextVersionService);
  }

  @AfterEach
  void tearDown() {
    TenantContext.clear();
  }

  private AgencyTopic existingDepartment() {
    var department = AgencyTopic.builder().topicId(42L).build();
    when(agencyTopicRepository.findByAgency_IdAndTopicId(7L, 42L))
        .thenReturn(Optional.of(department));
    return department;
  }

  private AgencyTopic existingDepartmentInTenant(Long agencyTenantId) {
    var department =
        AgencyTopic.builder()
            .topicId(42L)
            .agency(
                Agency.builder()
                    .id(7L)
                    .name("Test-Zentrum")
                    .consultingTypeId(1)
                    .tenantId(agencyTenantId)
                    .build())
            .build();
    when(agencyTopicRepository.findByAgency_IdAndTopicId(7L, 42L))
        .thenReturn(Optional.of(department));
    return department;
  }

  private LegalText sharedImprint() {
    return LegalText.builder()
        .id(101L)
        .kind(LegalTextKind.IMPRINT)
        .label("Geteiltes Impressum")
        .content("{\"de\":\"<p>alt</p>\"}")
        .publicationStatus(PublicationStatus.PUBLISHED)
        .build();
  }

  @Test
  void publish_Should_breakSharedLink_And_storeOwnText_When_departmentReferencesOne() {
    // ADR-014 amendment 2026-07-28: publishing under one Fachbereich leaves the shared Impressum
    // rather than rewriting it for every sibling department that the 0026 backfill merged onto the
    // same row.
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    var department = existingDepartment();
    var referenced = sharedImprint();
    department.setImprint(referenced);

    var status = service.publishDepartmentImprint(7L, 42L, Map.of("de", "<p>neu</p>"), true);

    assertThat(status).isEqualTo(PublicationStatus.PUBLISHED);

    var saved = ArgumentCaptor.forClass(AgencyTopic.class);
    verify(agencyTopicRepository).save(saved.capture());
    assertThat(saved.getValue().getImprint()).as("shared link must be broken").isNull();
    assertThat(saved.getValue().getContentImprint()).contains("neu");
    assertThat(saved.getValue().getPublicationStatusImprint())
        .isEqualTo(PublicationStatus.PUBLISHED);
    assertThat(referenced.getContent()).isEqualTo("{\"de\":\"<p>alt</p>\"}");
    assertThat(referenced.getPublicationStatus()).isEqualTo(PublicationStatus.PUBLISHED);
  }

  @Test
  void draftSave_Should_keepSharedLink_And_parkDraftInDraftColumn_When_departmentReferencesOne() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    var department = existingDepartment();
    var referenced = sharedImprint();
    department.setImprint(referenced);

    service.publishDepartmentImprint(7L, 42L, Map.of("de", "<p>entwurf</p>"), false);

    var saved = ArgumentCaptor.forClass(AgencyTopic.class);
    verify(agencyTopicRepository).save(saved.capture());
    assertThat(saved.getValue().getImprint()).as("draft must not unshare").isSameAs(referenced);
    assertThat(saved.getValue().getContentImprintDraft()).contains("entwurf");
    assertThat(saved.getValue().getContentImprint()).isNull();
    assertThat(referenced.getContent()).isEqualTo("{\"de\":\"<p>alt</p>\"}");
  }

  @Test
  void draftSave_Should_keepThePublishedImprintLive_When_theDepartmentIsPublished() {
    // ORISO-Admin#1724: a draft on a published Fachbereich imprint must not take it offline, lose
    // its wording or close its version.
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    final var department = existingDepartment();
    department.setId(4711L);
    department.setContentImprint("{\"de\":\"<p>live</p>\"}");
    department.setPublicationStatusImprint(PublicationStatus.PUBLISHED);

    var status = service.publishDepartmentImprint(7L, 42L, Map.of("de", "<p>entwurf</p>"), false);

    assertThat(status).isEqualTo(PublicationStatus.PUBLISHED);
    assertThat(department.getPublicationStatusImprint()).isEqualTo(PublicationStatus.PUBLISHED);
    assertThat(department.getContentImprint()).isEqualTo("{\"de\":\"<p>live</p>\"}");
    assertThat(department.getContentImprintDraft()).contains("entwurf");
    assertThat(department.getImprintDraftSavedAt()).isNotNull();
    verifyNoInteractions(legalTextVersionService);
  }

  @Test
  void publish_Should_promoteTheDraft_And_clearIt() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    final var department = existingDepartment();
    department.setId(4711L);
    department.setContentImprint("{\"de\":\"<p>live</p>\"}");
    department.setPublicationStatusImprint(PublicationStatus.PUBLISHED);
    department.setContentImprintDraft("{\"de\":\"<p>entwurf</p>\"}");
    department.setImprintDraftSavedAt(java.time.LocalDateTime.now());

    service.publishDepartmentImprint(7L, 42L, Map.of("de", "<p>neu</p>"), true);

    assertThat(department.getContentImprint()).contains("neu");
    assertThat(department.getContentImprintDraft()).isNull();
    assertThat(department.getImprintDraftSavedAt()).isNull();
    verify(legalTextVersionService)
        .recordPublication(
            eq(LegalTextLevel.DEPARTMENT),
            eq(4711L),
            eq(LegalTextKind.IMPRINT),
            any(),
            anyString(),
            org.mockito.ArgumentMatchers.isNull());
  }

  @Test
  void read_Should_returnTheDraft_withFlag_When_aPublishedDepartmentHasOne() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    var department = existingDepartment();
    var savedAt = java.time.LocalDateTime.of(2026, 12, 4, 10, 15, 30);
    department.setContentImprint("{\"de\":\"<p>live</p>\"}");
    department.setPublicationStatusImprint(PublicationStatus.PUBLISHED);
    department.setContentImprintDraft("{\"de\":\"<p>entwurf</p>\"}");
    department.setImprintDraftSavedAt(savedAt);

    var view = service.getDepartmentImprint(7L, 42L);

    assertThat(view.content()).isEqualTo("{\"de\":\"<p>entwurf</p>\"}");
    assertThat(view.publicationStatus()).isEqualTo(PublicationStatus.PUBLISHED);
    assertThat(view.hasDraft()).isTrue();
    assertThat(view.draftSavedAt()).isEqualTo(savedAt);
  }

  @Test
  void read_Should_flagNoDraft_When_onlyThePublishedTextExists() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    var department = existingDepartment();
    department.setContentImprint("{\"de\":\"<p>live</p>\"}");
    department.setPublicationStatusImprint(PublicationStatus.PUBLISHED);

    var view = service.getDepartmentImprint(7L, 42L);

    assertThat(view.hasDraft()).isFalse();
    assertThat(view.draftSavedAt()).isNull();
  }

  @Test
  void discardDraft_Should_clearOnlyTheDraft() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    final var department = existingDepartment();
    department.setContentImprint("{\"de\":\"<p>live</p>\"}");
    department.setPublicationStatusImprint(PublicationStatus.PUBLISHED);
    department.setContentImprintDraft("{\"de\":\"<p>entwurf</p>\"}");
    department.setImprintDraftSavedAt(java.time.LocalDateTime.now());

    service.discardDepartmentImprintDraft(7L, 42L);

    assertThat(department.getContentImprintDraft()).isNull();
    assertThat(department.getImprintDraftSavedAt()).isNull();
    assertThat(department.getContentImprint()).isEqualTo("{\"de\":\"<p>live</p>\"}");
    assertThat(department.getPublicationStatusImprint()).isEqualTo(PublicationStatus.PUBLISHED);
    verify(agencyTopicRepository).save(department);
    verifyNoInteractions(legalTextVersionService);
  }

  @Test
  void discardDraft_Should_clearALegacyInlineDraft_When_nothingIsPublished() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    final var department = existingDepartment();
    department.setContentImprint("{\"de\":\"<p>alter entwurf</p>\"}");
    department.setPublicationStatusImprint(PublicationStatus.DRAFT);

    service.discardDepartmentImprintDraft(7L, 42L);

    assertThat(department.getContentImprint()).isNull();
  }

  @Test
  void discardDraft_Should_throwAccessDenied_When_restrictedAdminDoesNotOwnTheAgency() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(true);
    when(authenticatedUser.requireUserId()).thenReturn("admin-1");
    when(userAdminService.getAdminUserAgencyIds("admin-1")).thenReturn(List.of(99L));

    assertThatExceptionOfType(AgencyAccessDeniedException.class)
        .isThrownBy(() -> service.discardDepartmentImprintDraft(7L, 42L));
    verify(agencyTopicRepository, never()).save(any());
  }

  @Test
  void read_Should_returnReferencedLegalText_When_departmentReferencesOne_AndHasNoPendingDraft() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    var department = existingDepartment();
    department.setImprint(
        LegalText.builder()
            .id(101L)
            .kind(LegalTextKind.IMPRINT)
            .label("Geteiltes Impressum")
            .content("{\"de\":\"<p>geteilt</p>\"}")
            .publicationStatus(PublicationStatus.PUBLISHED)
            .build());

    var view = service.getDepartmentImprint(7L, 42L);

    assertThat(view.content()).isEqualTo("{\"de\":\"<p>geteilt</p>\"}");
    assertThat(view.publicationStatus()).isEqualTo(PublicationStatus.PUBLISHED);
  }

  @Test
  void read_Should_returnPendingDraft_When_departmentHasDraftAlongsideReference() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    var department = existingDepartment();
    department.setContentImprint("{\"de\":\"<p>entwurf</p>\"}");
    department.setPublicationStatusImprint(PublicationStatus.DRAFT);
    department.setImprint(
        LegalText.builder()
            .id(101L)
            .kind(LegalTextKind.IMPRINT)
            .label("Geteiltes Impressum")
            .content("{\"de\":\"<p>geteilt</p>\"}")
            .publicationStatus(PublicationStatus.PUBLISHED)
            .build());

    var view = service.getDepartmentImprint(7L, 42L);

    assertThat(view.content()).isEqualTo("{\"de\":\"<p>entwurf</p>\"}");
    assertThat(view.publicationStatus()).isEqualTo(PublicationStatus.DRAFT);
    assertThat(view.hasDraft()).as("a legacy inline draft is still a draft").isTrue();
  }

  @Test
  void publish_Should_sanitizeStoreAsJsonMap_andSetPublished_ForFullAgencyAdmin() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    existingDepartment();

    var status =
        service.publishDepartmentImprint(
            7L,
            42L,
            Map.of("de", "<p onclick=\"steal()\">Impressum <script>bad()</script></p>"),
            true);

    // a full admin is never scoped-checked against agency ids
    verifyNoInteractions(userAdminService);
    assertThat(status).isEqualTo(PublicationStatus.PUBLISHED);

    var saved = ArgumentCaptor.forClass(AgencyTopic.class);
    verify(agencyTopicRepository).save(saved.capture());
    assertThat(saved.getValue().getPublicationStatusImprint())
        .isEqualTo(PublicationStatus.PUBLISHED);
    var storedJson = saved.getValue().getContentImprint();
    assertThat(storedJson).startsWith("{").contains("\"de\":");
    // dangerous markup removed, text kept
    assertThat(storedJson).contains("Impressum").doesNotContain("script").doesNotContain("onclick");
    assertThat(saved.getValue().getUpdateDate()).isNotNull();
  }

  @Test
  void publish_Should_recordAnImmutableVersion_ForTheDepartmentLevel() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    var department = existingDepartment();
    department.setId(4711L);
    department.setAgency(Agency.builder().id(7L).name("BS").consultingTypeId(1).tenantId(3L).build());

    service.publishDepartmentImprint(7L, 42L, Map.of("de", "<p>neu</p>"), true);

    // The imprint is an information duty, never a consent gate (ADR-021 decision 7) - but "which
    // imprint was reachable when" still has to be answerable, so it gets the same history.
    verify(legalTextVersionService)
        .recordPublication(
            eq(LegalTextLevel.DEPARTMENT),
            eq(4711L),
            eq(LegalTextKind.IMPRINT),
            eq(3L),
            anyString(), any());
  }

  @Test
  void publish_Should_setDraft_When_publishFalse() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    existingDepartment();

    var status = service.publishDepartmentImprint(7L, 42L, Map.of("de", "<p>Entwurf</p>"), false);

    assertThat(status).isEqualTo(PublicationStatus.DRAFT);
  }

  @Test
  void publish_Should_notTouchTheDppSiblingFields() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    var department = existingDepartment();
    department.setContentDpp("{\"de\":\"<p>DSE</p>\"}");
    department.setPublicationStatus(PublicationStatus.PUBLISHED);

    service.publishDepartmentImprint(7L, 42L, Map.of("de", "<p>Impressum</p>"), false);

    // the imprint lifecycle is independent of the DPP lifecycle on the same department row
    assertThat(department.getContentDpp()).isEqualTo("{\"de\":\"<p>DSE</p>\"}");
    assertThat(department.getPublicationStatus()).isEqualTo(PublicationStatus.PUBLISHED);
    assertThat(department.getPublicationStatusImprint()).isEqualTo(PublicationStatus.DRAFT);
  }

  @Test
  void publish_Should_allow_When_restrictedAdminOwnsTheAgency() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(true);
    when(authenticatedUser.requireUserId()).thenReturn("admin-1");
    when(userAdminService.getAdminUserAgencyIds("admin-1")).thenReturn(List.of(7L, 9L));
    existingDepartment();

    var status = service.publishDepartmentImprint(7L, 42L, Map.of("de", "<p>ok</p>"), true);

    assertThat(status).isEqualTo(PublicationStatus.PUBLISHED);
    verify(agencyTopicRepository).save(any());
  }

  @Test
  void publish_Should_throwAccessDenied_When_restrictedAdminDoesNotOwnTheAgency() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(true);
    when(authenticatedUser.requireUserId()).thenReturn("admin-1");
    when(userAdminService.getAdminUserAgencyIds("admin-1")).thenReturn(List.of(9L));

    assertThatExceptionOfType(AgencyAccessDeniedException.class)
        .isThrownBy(() -> service.publishDepartmentImprint(7L, 42L, Map.of("de", "<p>x</p>"), true));

    // IDOR guard runs before any load or write
    verify(agencyTopicRepository, never()).findByAgency_IdAndTopicId(any(), any());
    verify(agencyTopicRepository, never()).save(any());
  }

  @Test
  void publish_Should_throwAccessDenied_When_fullAdminEditsAnotherTenantsAgency() {
    // full admin (not restricted) of tenant 1 tries to edit an agency belonging to tenant 2
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    when(authenticatedUser.getTenantId()).thenReturn(1L);
    existingDepartmentInTenant(2L);

    assertThatExceptionOfType(AgencyAccessDeniedException.class)
        .isThrownBy(() -> service.publishDepartmentImprint(7L, 42L, Map.of("de", "<p>x</p>"), true));
    verify(agencyTopicRepository, never()).save(any());
  }

  @Test
  void publish_Should_allow_When_fullAdminEditsOwnTenantsAgency() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    when(authenticatedUser.getTenantId()).thenReturn(1L);
    existingDepartmentInTenant(1L);

    var status = service.publishDepartmentImprint(7L, 42L, Map.of("de", "<p>ok</p>"), true);

    assertThat(status).isEqualTo(PublicationStatus.PUBLISHED);
    verify(agencyTopicRepository).save(any());
  }

  @Test
  void publish_Should_throwNotFound_When_departmentMissing() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    when(agencyTopicRepository.findByAgency_IdAndTopicId(7L, 99L)).thenReturn(Optional.empty());

    assertThatExceptionOfType(NotFoundException.class)
        .isThrownBy(() -> service.publishDepartmentImprint(7L, 99L, Map.of("de", "<p>x</p>"), true));
    verify(agencyTopicRepository, never()).save(any());
  }

  @Test
  void publish_Should_keepAllowedFormattingAndLinks() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    var department = existingDepartment();

    service.publishDepartmentImprint(
        7L, 42L, Map.of("de", "<strong>Anbieter</strong> <a href=\"https://caritas.de\">Info</a>"),
        true);

    // guards against a regression to the strip-everything sanitize() policy
    var stored = department.getContentImprint();
    assertThat(stored).contains("<strong>").contains("Anbieter");
    assertThat(stored).contains("href").contains("https://caritas.de");
  }

  @Test
  void publish_Should_passThroughMetaSuffixedKeysUnsanitized() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    var department = existingDepartment();
    // translation-metadata convention: __meta-suffixed keys carry JSON, not HTML - sanitising
    // them would destroy the payload; they pass through after the STRICT schema validation
    // (shared LegalContentSanitizer — the former lenient parse-only check is gone)
    var metaJson = "{\"mt\":true,\"src\":\"de\",\"at\":\"2026-07-16T10:00:00Z\"}";

    service.publishDepartmentImprint(
        7L, 42L, Map.of("de", "<p>Impressum</p>", "de__meta", metaJson), true);

    var stored = department.getContentImprint();
    assertThat(stored).contains("\"de__meta\":");
    // the JSON payload survives verbatim (an HTML sanitizer would have escaped the quotes away)
    assertThat(stored).contains("mt").contains("src");
  }

  @Test
  void publish_Should_rejectMetaWithUnknownFields() {
    // the imprint path used to accept arbitrary JSON behind the __meta suffix — with the shared
    // strict validation, unknown fields are rejected like on the DPP path
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    existingDepartment();

    assertThatExceptionOfType(BadRequestException.class)
        .isThrownBy(
            () ->
                service.publishDepartmentImprint(
                    7L,
                    42L,
                    Map.of("de__meta", "{\"source\":\"machine\",\"reviewed\":false}"),
                    true));
    verify(agencyTopicRepository, never()).save(any());
  }

  @Test
  void publish_Should_rejectMetaSuffixedKeys_When_valueIsNotValidJson() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    existingDepartment();

    assertThatExceptionOfType(BadRequestException.class)
        .isThrownBy(
            () ->
                service.publishDepartmentImprint(
                    7L, 42L, Map.of("de__meta", "not-json{"), true));
    verify(agencyTopicRepository, never()).save(any());
  }

  @Test
  void getDepartmentImprint_Should_returnStoredContentAndStatus() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    var department = existingDepartment();
    department.setContentImprint("{\"de\":\"<p>Impressum</p>\"}");
    department.setPublicationStatusImprint(PublicationStatus.PUBLISHED);

    var view = service.getDepartmentImprint(7L, 42L);

    assertThat(view.content()).isEqualTo("{\"de\":\"<p>Impressum</p>\"}");
    assertThat(view.publicationStatus()).isEqualTo(PublicationStatus.PUBLISHED);
  }

  @Test
  void getDepartmentImprint_Should_throwAccessDenied_When_restrictedAdminDoesNotOwnTheAgency() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(true);
    when(authenticatedUser.requireUserId()).thenReturn("admin-1");
    when(userAdminService.getAdminUserAgencyIds("admin-1")).thenReturn(List.of(9L));

    assertThatExceptionOfType(AgencyAccessDeniedException.class)
        .isThrownBy(() -> service.getDepartmentImprint(7L, 42L));
    verify(agencyTopicRepository, never()).findByAgency_IdAndTopicId(any(), any());
  }

  @Test
  void getDepartmentImprint_Should_throwNotFound_When_departmentMissing() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    when(agencyTopicRepository.findByAgency_IdAndTopicId(7L, 99L)).thenReturn(Optional.empty());

    assertThatExceptionOfType(NotFoundException.class)
        .isThrownBy(() -> service.getDepartmentImprint(7L, 99L));
  }

  @Test
  void draftAfterPublish_Should_keepThePublishedWording() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    var department = existingDepartment();

    service.publishDepartmentImprint(7L, 42L, Map.of("de", "<p>final</p>"), true);
    assertThat(department.getPublicationStatusImprint()).isEqualTo(PublicationStatus.PUBLISHED);

    var status = service.publishDepartmentImprint(7L, 42L, Map.of("de", "<p>revised</p>"), false);

    assertThat(status).isEqualTo(PublicationStatus.PUBLISHED);
    assertThat(department.getPublicationStatusImprint()).isEqualTo(PublicationStatus.PUBLISHED);
    assertThat(department.getContentImprint()).contains("final").doesNotContain("revised");
    assertThat(department.getContentImprintDraft()).contains("revised");
  }

  @Test
  void publish_Should_storeEmptyJsonObject_When_contentIsNull() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    var department = existingDepartment();

    var status = service.publishDepartmentImprint(7L, 42L, null, true);

    assertThat(status).isEqualTo(PublicationStatus.PUBLISHED);
    assertThat(department.getContentImprint()).isEqualTo("{}");
  }

  @Test
  void publish_Should_coerceNullTranslationValueToEmptyString() {
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
    var department = existingDepartment();
    var content = new java.util.HashMap<String, String>();
    content.put("de", null);

    service.publishDepartmentImprint(7L, 42L, content, true);

    assertThat(department.getContentImprint()).isEqualTo("{\"de\":\"\"}");
  }
}
