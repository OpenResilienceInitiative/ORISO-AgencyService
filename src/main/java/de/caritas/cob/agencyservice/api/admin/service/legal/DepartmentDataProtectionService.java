package de.caritas.cob.agencyservice.api.admin.service.legal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import de.caritas.cob.agencyservice.api.admin.service.UserAdminService;
import de.caritas.cob.agencyservice.api.exception.httpresponses.AgencyAccessDeniedException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.BadRequestException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.InternalServerErrorException;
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
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publishes a department's ({@code Fachbereich} = agency × topic) own data privacy policy (DPP).
 *
 * <p>This is the AgencyService counterpart to the TenantService DPA publish flow: the admin authors
 * multilingual HTML in the panel's editor; here it is (a) authorised against the caller's agencies
 * so a restricted agency admin cannot write another agency's Fachbereich (IDOR guard), (b) OWASP
 * sanitised per translation, and (c) stored as a JSON language→HTML map in {@code
 * agency_topic.content_dpp} — mirroring how the tenant privacy/DPA content is persisted so the admin
 * UI can reuse the same language-aware viewer.
 *
 * <p>Like {@link DepartmentImprintService}, {@code __meta}-suffixed keys (the platform-wide
 * translation-metadata convention) carry JSON, not HTML: running them through the HTML sanitizer
 * would corrupt the payload (quotes become entities → invalid JSON), so they are passed through
 * unsanitised. Because this metadata is stored verbatim and later served publicly, it is validated
 * against a strict schema (see {@link LegalContentSanitizer}) rather than a mere parse check, so no
 * unsanitised free text can hide behind the suffix.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class DepartmentDataProtectionService {

  private final @NonNull AgencyTopicRepository agencyTopicRepository;
  private final @NonNull LegalContentSanitizer legalContentSanitizer;
  private final @NonNull AuthenticatedUser authenticatedUser;
  private final @NonNull UserAdminService userAdminService;
  private final @NonNull LegalTextVersionService legalTextVersionService;
  private final @NonNull ConsentTextService consentTextService;

  /**
   * Sanitises and stores the department's DPP for the given agency × topic.
   *
   * <p>{@code publish=true} makes the text the department's published policy, promotes and clears
   * any pending draft and records a version. {@code publish=false} only stores a draft next to the
   * published text (ORISO-Admin#1724): what the public is served, the published wording and the
   * version history stay exactly as they were.
   *
   * @return the department's publication status afterwards — a draft-save leaves it unchanged
   */
  @Transactional
  public PublicationStatus publishDepartmentDataPrivacy(
      Long agencyId,
      Long topicId,
      Map<String, String> content,
      Map<String, String> consentText,
      boolean publish) {
    assertRestrictedAdminOwnsAgency(agencyId);

    AgencyTopic department =
        agencyTopicRepository
            .findByAgency_IdAndTopicId(agencyId, topicId)
            .orElseThrow(NotFoundException::new);

    assertCallerTenantMatches(department.getAgency());

    var sanitizedJson = legalContentSanitizer.sanitizeToJson(content);
    // ADR-021 decision 2: validated BEFORE anything is written, so a consent text missing the
    // mandatory token leaves the stored document untouched instead of half-updating it.
    // "Absent keeps": an Admin build that predates this field must not wipe the Träger's sentence
    // by publishing a policy body (see ConsentTextService#resolveForUpdate). The sentence kept is
    // the one the admin is editing — the draft's when there is one.
    var sanitizedConsent =
        consentTextService.resolveForUpdate(editableConsentText(department), consentText, publish);
    var now = LocalDateTime.now();

    if (!publish) {
      // ORISO-Admin#1724: a draft is stored beside the published text, never in it. Overwriting
      // the published column and flipping the status to DRAFT used to take a live policy offline
      // (the public fell through to the agency/Träger text) and lose its wording. The reference
      // to a shared object is kept as well, so the public keeps resolving the inherited text.
      department.setContentDppDraft(sanitizedJson);
      department.setConsentTextDraft(sanitizedConsent);
      department.setDppDraftSavedAt(now.truncatedTo(ChronoUnit.MICROS));
      department.setUpdateDate(now);
      agencyTopicRepository.save(department);
      // ADR-021 decision 3: a draft-save writes no version and closes none — that is the #212
      // distinction update_date could never make.
      return publicStatus(department);
    }

    // ADR-014 amendment 2026-07-28: never write through to the referenced shared object. The 0026
    // backfill merged byte-identical departments onto one row, so writing through would silently
    // republish every sibling Fachbereich. Publishing means "this department leaves the shared
    // text": the reference is dropped and the text becomes the department's own.
    department.setDpp(null);
    department.setContentDpp(sanitizedJson);
    department.setConsentText(sanitizedConsent);
    department.setPublicationStatus(PublicationStatus.PUBLISHED);
    clearDraft(department);
    department.setUpdateDate(now);
    agencyTopicRepository.save(department);

    // ADR-021 decision 3: only a real publish snapshots the wording.
    legalTextVersionService.recordPublication(
        LegalTextLevel.DEPARTMENT,
        department.getId(),
        LegalTextKind.DPP,
        department.getAgency() == null ? null : department.getAgency().getTenantId(),
        sanitizedJson,
        sanitizedConsent);

    return PublicationStatus.PUBLISHED;
  }

  /**
   * Discards the department's pending DPP draft. The published text, its status and its version
   * history are untouched; discarding when there is no draft is a no-op.
   *
   * <p>A draft saved before the draft columns existed sits inline with status {@code DRAFT} (see
   * {@link #hasLegacyInlineDraft}); it never reached the public, so it is cleared as well. A {@code
   * 0026} backfill leftover is not a draft and stays.
   */
  @Transactional
  public void discardDepartmentDataPrivacyDraft(Long agencyId, Long topicId) {
    assertRestrictedAdminOwnsAgency(agencyId);

    AgencyTopic department =
        agencyTopicRepository
            .findByAgency_IdAndTopicId(agencyId, topicId)
            .orElseThrow(NotFoundException::new);

    assertCallerTenantMatches(department.getAgency());

    if (hasLegacyInlineDraft(department)) {
      department.setContentDpp(null);
      department.setConsentText(null);
    }
    clearDraft(department);
    department.setUpdateDate(LocalDateTime.now());
    agencyTopicRepository.save(department);
  }

  /**
   * Reads the department's DPP to prefill the admin editor: the pending draft when there is one,
   * otherwise the stored text. Same authorisation as the write path: restricted admins scoped to
   * their own agencies plus the cross-tenant guard.
   */
  @Transactional(readOnly = true)
  public DepartmentDataProtectionView getDepartmentDataPrivacy(Long agencyId, Long topicId) {
    assertRestrictedAdminOwnsAgency(agencyId);

    AgencyTopic department =
        agencyTopicRepository
            .findByAgency_IdAndTopicId(agencyId, topicId)
            .orElseThrow(NotFoundException::new);

    assertCallerTenantMatches(department.getAgency());

    if (department.getContentDppDraft() != null) {
      return new DepartmentDataProtectionView(
          department.getContentDppDraft(),
          department.getConsentTextDraft(),
          publicStatus(department),
          true,
          department.getDppDraftSavedAt());
    }

    LegalText referenced = department.getDpp();
    if (referenced != null && !hasPendingDraft(department, referenced)) {
      return new DepartmentDataProtectionView(
          referenced.getContent(), referenced.getConsentText(), referenced.getPublicationStatus());
    }
    boolean legacyDraft = hasLegacyInlineDraft(department);
    return new DepartmentDataProtectionView(
        department.getContentDpp(),
        department.getConsentText(),
        department.getPublicationStatus(),
        legacyDraft,
        legacyDraft ? department.getUpdateDate() : null);
  }

  /** The consent sentence the admin is editing: the draft's when one is pending. */
  private static String editableConsentText(AgencyTopic department) {
    return department.getContentDppDraft() != null
        ? department.getConsentTextDraft()
        : department.getConsentText();
  }

  /**
   * What the public is served at this level: a referenced shared object decides by its own status
   * (ADR-014), otherwise the department's own.
   */
  private static PublicationStatus publicStatus(AgencyTopic department) {
    LegalText referenced = department.getDpp();
    return referenced != null
        ? referenced.getPublicationStatus()
        : department.getPublicationStatus();
  }

  private static void clearDraft(AgencyTopic department) {
    department.setContentDppDraft(null);
    department.setConsentTextDraft(null);
    department.setDppDraftSavedAt(null);
  }

  /**
   * A draft saved inline before the draft columns existed: unpublished inline content that is not
   * a {@code 0026} backfill leftover of the referenced text.
   */
  private boolean hasLegacyInlineDraft(AgencyTopic department) {
    if (department.getContentDpp() == null
        || department.getPublicationStatus() != PublicationStatus.DRAFT) {
      return false;
    }
    LegalText referenced = department.getDpp();
    return referenced == null || hasPendingDraft(department, referenced);
  }

  /**
   * Tells an admin's unpublished draft apart from a {@code 0026} backfill leftover, both of which
   * appear as inline content next to a live reference.
   *
   * <p>The backfill copied the inline text into the shared object <em>verbatim</em> and left the
   * column as a rollback anchor, so a leftover is byte-identical to what it references and must
   * keep resolving through the reference. A draft is inline content that differs from the
   * referenced text and is still {@code DRAFT} — the editor has to show the admin their own
   * unfinished work, while the public keeps seeing the inherited text.
   */
  private boolean hasPendingDraft(AgencyTopic department, LegalText referenced) {
    var draft = department.getContentDpp();
    return draft != null
        && department.getPublicationStatus() == PublicationStatus.DRAFT
        && !draft.equals(referenced.getContent());
  }

  /**
   * Restricted agency admins may only touch agencies they administer (mirrors {@code
   * AgencyUpdatePermissionValidator}). Full agency admins are handled by the tenant guard below.
   */
  private void assertRestrictedAdminOwnsAgency(Long agencyId) {
    if (authenticatedUser.hasRestrictedAgencyPriviliges()) {
      var adminAgencyIds = userAdminService.getAdminUserAgencyIds(authenticatedUser.requireUserId());
      if (adminAgencyIds == null || !adminAgencyIds.contains(agencyId)) {
        log.warn(
            "Admin user {} may not edit the data privacy policy of agency {}",
            authenticatedUser.getUserId(),
            agencyId);
        throw new AgencyAccessDeniedException();
      }
    }
  }

  /**
   * Cross-tenant guard (mirrors {@code AgencyTenantValidator}): a full agency admin of tenant A must
   * not edit tenant B's Fachbereich. Necessary because the Hibernate tenant filter is not installed
   * when {@code multitenancy.enabled=false} (all deployed profiles), so agency-id membership alone
   * does not scope full admins. Tenant {@code 0} (super/technical) and single-tenant mode (no tenant
   * in context) are unrestricted.
   */
  private void assertCallerTenantMatches(Agency agency) {
    Long effectiveTenantId = resolveEffectiveTenantId();
    if (effectiveTenantId == null || effectiveTenantId.equals(0L)) {
      return;
    }
    if (agency == null || !effectiveTenantId.equals(agency.getTenantId())) {
      log.warn(
          "Admin user {} (tenant {}) may not edit the data privacy policy of agency {} (tenant {})",
          authenticatedUser.getUserId(),
          effectiveTenantId,
          agency == null ? null : agency.getId(),
          agency == null ? null : agency.getTenantId());
      throw new AgencyAccessDeniedException();
    }
  }

  private Long resolveEffectiveTenantId() {
    Long tenantIdFromAuth = authenticatedUser.getTenantId();
    return tenantIdFromAuth != null ? tenantIdFromAuth : TenantContext.getCurrentTenant();
  }
}
