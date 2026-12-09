package de.caritas.cob.agencyservice.api.admin.service.legal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.caritas.cob.agencyservice.api.exception.httpresponses.BadRequestException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.ConflictException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.HttpStatusExceptionReason;
import de.caritas.cob.agencyservice.api.exception.httpresponses.InternalServerErrorException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.NotFoundException;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyRepository;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopic;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopicRepository;
import de.caritas.cob.agencyservice.api.repository.agencytopic.PublicationStatus;
import de.caritas.cob.agencyservice.api.repository.legaltext.AgencyLegalDraft;
import de.caritas.cob.agencyservice.api.repository.legaltext.AgencyLegalDraftRepository;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalTextKind;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalTextLevel;
import de.caritas.cob.agencyservice.api.service.legal.DepartmentLegalPublicationState;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publishes the Beratungsstelle's agency-wide draft in one transaction (ORISO-Admin#1724).
 *
 * <p>Before this the Admin published in three separate requests (save draft → agency update →
 * delete draft), and nothing could reach the Fachbereiche that had published a text of their own:
 * a template the Träger meant for every Fachbereich silently stopped at them. Here, in one
 * transaction:
 *
 * <ol>
 *   <li>the draft wording becomes the agency text (level 3, "what is stored, applies");
 *   <li>a privacy draft that came from a Träger template takes the template's consent sentence
 *       along (ADR-021 decision 4). An agency-wide draft the Beratungsstelle wrote itself stays
 *       consent-free (#862) and leaves the stored sentence alone;
 *   <li>the ADR-021 version history records the new agency text;
 *   <li>the Fachbereiche the adoption named in {@code replaceTopicIds} leave their own text and
 *       inherit the new agency text again. The department's reference to a shared {@code
 *       legal_text} row is dropped, never written through (ADR-014 amendment 2026-07-28), and its
 *       open department version is superseded because it stopped applying;
 *   <li>the draft is deleted.
 * </ol>
 */
@Service
@RequiredArgsConstructor
public class AgencyLegalDraftPublicationService {

  private static final TypeReference<LinkedHashMap<String, String>> LANGUAGE_MAP =
      new TypeReference<>() {};

  private final @NonNull AgencyRepository agencyRepository;
  private final @NonNull AgencyLegalDraftRepository draftRepository;
  private final @NonNull AgencyTopicRepository agencyTopicRepository;
  private final @NonNull LegalAdminAccessGuard accessGuard;
  private final @NonNull ConsentTextService consentTextService;
  private final @NonNull LegalTextVersionService legalTextVersionService;
  private final ObjectMapper objectMapper = new ObjectMapper();

  /** The topic ids of the Fachbereiche that now inherit the agency text again. */
  public record PublicationResult(List<Long> releasedTopicIds) {}

  @Transactional
  public PublicationResult publish(Long agencyId, LegalTextKind kind, String revision) {
    accessGuard.assertRestrictedAdminOwnsAgency(agencyId);
    if (revision == null || revision.isBlank()) {
      throw new BadRequestException("Draft revision is required");
    }
    Agency agency = agencyRepository.findLockedById(agencyId).orElseThrow(NotFoundException::new);
    accessGuard.assertCallerTenantMatches(agency);
    var draft =
        draftRepository
            .findLockedByAgencyIdAndKind(agencyId, kind)
            .orElseThrow(AgencyLegalDraftPublicationService::conflict);
    if (!AgencyLegalProposalService.draftRevision(draft).equals(revision)) {
      throw conflict();
    }
    var wording = read(draft.getContent());
    if (wording.isEmpty()) {
      throw new BadRequestException("An empty draft cannot be published");
    }

    var now = LocalDateTime.now();
    if (kind == LegalTextKind.DPP) {
      publishPolicy(agency, draft);
    } else {
      publishImprint(agency, draft);
    }
    agency.setUpdateDate(now);
    agencyRepository.save(agency);

    var released =
        release(
            agencyId, kind, Set.copyOf(AgencyLegalProposalService.replaceTopicIds(draft)), now);
    draftRepository.delete(draft);
    return new PublicationResult(released);
  }

  private void publishPolicy(Agency agency, AgencyLegalDraft draft) {
    var storedContent = agency.getContentDpp();
    var storedConsent = agency.getConsentText();
    // Only a template carries a sentence meant for publication; an own agency-wide draft carries
    // the inherited one merely as the editor's copy (#862) and must not stamp it as agency-owned.
    Map<String, String> sentence =
        draft.getOriginProposalId() == null ? null : read(draft.getConsentText());
    var consent = consentTextService.resolveForUpdate(storedConsent, sentence, true);
    agency.setContentDpp(draft.getContent());
    agency.setConsentText(consent);
    if (!Objects.equals(storedContent, draft.getContent())
        || !Objects.equals(storedConsent, consent)) {
      legalTextVersionService.recordPublication(
          LegalTextLevel.AGENCY,
          agency.getId(),
          LegalTextKind.DPP,
          agency.getTenantId(),
          draft.getContent(),
          consent);
    }
  }

  private void publishImprint(Agency agency, AgencyLegalDraft draft) {
    var storedContent = agency.getContentImprint();
    agency.setContentImprint(draft.getContent());
    if (!Objects.equals(storedContent, draft.getContent())) {
      legalTextVersionService.recordPublication(
          LegalTextLevel.AGENCY,
          agency.getId(),
          LegalTextKind.IMPRINT,
          agency.getTenantId(),
          draft.getContent(),
          null);
    }
  }

  /**
   * Only a Fachbereich that really has a published text of its own is released: one that already
   * inherits keeps whatever unpublished draft it holds. A released Fachbereich also loses its
   * pending draft of that text: the admin chose to replace its own text, and a draft of it left
   * behind would reopen in the editor and re-fork the Fachbereich with one publish (#1724).
   */
  private List<Long> release(
      Long agencyId, LegalTextKind kind, Set<Long> topicIds, LocalDateTime now) {
    if (topicIds.isEmpty()) {
      return List.of();
    }
    var released = new ArrayList<AgencyTopic>();
    for (AgencyTopic department : agencyTopicRepository.findAllByAgencyId(agencyId)) {
      if (!topicIds.contains(department.getTopicId()) || !hasOwnText(department, kind)) {
        continue;
      }
      if (kind == LegalTextKind.DPP) {
        department.setDpp(null);
        department.setContentDpp(null);
        department.setConsentText(null);
        department.setPublicationStatus(PublicationStatus.DRAFT);
        department.setContentDppDraft(null);
        department.setConsentTextDraft(null);
        department.setDppDraftSavedAt(null);
      } else {
        department.setImprint(null);
        department.setContentImprint(null);
        department.setPublicationStatusImprint(PublicationStatus.DRAFT);
        department.setContentImprintDraft(null);
        department.setImprintDraftSavedAt(null);
      }
      department.setUpdateDate(now);
      agencyTopicRepository.save(department);
      legalTextVersionService.supersedeCurrent(LegalTextLevel.DEPARTMENT, department.getId(), kind);
      released.add(department);
    }
    return released.stream()
        .map(AgencyTopic::getTopicId)
        .sorted(Comparator.naturalOrder())
        .toList();
  }

  private static boolean hasOwnText(AgencyTopic department, LegalTextKind kind) {
    return kind == LegalTextKind.DPP
        ? DepartmentLegalPublicationState.hasPublishedDpp(department)
        : DepartmentLegalPublicationState.hasPublishedImprint(department);
  }

  private Map<String, String> read(String json) {
    if (json == null || json.isBlank()) {
      return Map.of();
    }
    try {
      var map = objectMapper.readValue(json, LANGUAGE_MAP);
      return map == null ? Map.of() : map;
    } catch (JsonProcessingException e) {
      throw new InternalServerErrorException("Could not read the stored agency legal draft", e);
    }
  }

  private static ConflictException conflict() {
    return new ConflictException(HttpStatusExceptionReason.LEGAL_DRAFT_REVISION_CONFLICT);
  }
}
