package de.caritas.cob.agencyservice.api.admin.service.legal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.caritas.cob.agencyservice.api.exception.httpresponses.BadRequestException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.ConflictException;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyRepository;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopic;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopicRepository;
import de.caritas.cob.agencyservice.api.repository.agencytopic.PublicationStatus;
import de.caritas.cob.agencyservice.api.repository.legaltext.AgencyLegalDraft;
import de.caritas.cob.agencyservice.api.repository.legaltext.AgencyLegalDraftRepository;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalText;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalTextKind;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalTextLevel;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AgencyLegalDraftPublicationServiceTest {

  private static final String TEMPLATE = "{\"de\":\"<p>Vorlage</p>\"}";
  private static final String TEMPLATE_CONSENT = "{\"de\":\"Ich stimme der ${dataProtection} zu\"}";

  @Mock private AgencyRepository agencyRepository;
  @Mock private AgencyLegalDraftRepository draftRepository;
  @Mock private AgencyTopicRepository agencyTopicRepository;
  @Mock private LegalAdminAccessGuard accessGuard;
  @Mock private ConsentTextService consentTextService;
  @Mock private LegalTextVersionService legalTextVersionService;

  private AgencyLegalDraftPublicationService service;
  private Agency agency;

  @BeforeEach
  void setUp() {
    service =
        new AgencyLegalDraftPublicationService(
            agencyRepository,
            draftRepository,
            agencyTopicRepository,
            accessGuard,
            consentTextService,
            legalTextVersionService);
    agency =
        Agency.builder()
            .id(7L)
            .name("Beratungsstelle")
            .consultingTypeId(1)
            .createDate(LocalDateTime.now())
            .updateDate(LocalDateTime.now())
            .tenantId(1L)
            .contentDpp("{\"de\":\"<p>alt</p>\"}")
            .consentText("{\"de\":\"alte Zustimmung\"}")
            .build();
    lenient().when(agencyRepository.findLockedById(7L)).thenReturn(Optional.of(agency));
    lenient().when(agencyRepository.save(any())).thenAnswer(i -> i.getArgument(0));
    lenient()
        .when(consentTextService.resolveForUpdate(any(), anyMap(), eq(true)))
        .thenReturn(TEMPLATE_CONSENT);
    lenient()
        .when(consentTextService.resolveForUpdate(any(), isNull(), eq(true)))
        .thenAnswer(i -> i.getArgument(0));
  }

  @Test
  void anAdoptedPrivacyTemplateGoesLiveWithItsConsentSentence() {
    givenDraft(LegalTextKind.DPP, 5L, null);

    var result = service.publish(7L, LegalTextKind.DPP, "row:3");

    assertThat(agency.getContentDpp()).isEqualTo(TEMPLATE);
    assertThat(agency.getConsentText()).isEqualTo(TEMPLATE_CONSENT);
    verify(consentTextService)
        .resolveForUpdate("{\"de\":\"alte Zustimmung\"}", Map.of("de", "Ich stimme der ${dataProtection} zu"), true);
    verify(legalTextVersionService)
        .recordPublication(
            LegalTextLevel.AGENCY, 7L, LegalTextKind.DPP, 1L, TEMPLATE, TEMPLATE_CONSENT);
    verify(draftRepository).delete(any(AgencyLegalDraft.class));
    assertThat(result.releasedTopicIds()).isEmpty();
  }

  @Test
  void anOwnAgencyWideDraftKeepsTheStoredConsentSentence() {
    // #862: "Alle Fachbereiche" is consent-free unless the draft came from a template.
    givenDraft(LegalTextKind.DPP, null, null);

    service.publish(7L, LegalTextKind.DPP, "row:3");

    assertThat(agency.getContentDpp()).isEqualTo(TEMPLATE);
    assertThat(agency.getConsentText()).isEqualTo("{\"de\":\"alte Zustimmung\"}");
  }

  @Test
  void theChosenFachbereicheLeaveTheirOwnTextAndInheritTheTemplate() {
    givenDraft(LegalTextKind.DPP, 5L, "40,41,42");
    var shared = LegalText.builder().id(900L).content("{\"de\":\"geteilt\"}").build();
    shared.setPublicationStatus(PublicationStatus.PUBLISHED);
    var inline = topic(400L, 40L);
    inline.setContentDpp("{\"de\":\"eigen\"}");
    inline.setConsentText("{\"de\":\"eigene Zustimmung\"}");
    inline.setPublicationStatus(PublicationStatus.PUBLISHED);
    inline.setContentDppDraft("{\"de\":\"alter Entwurf\"}");
    inline.setConsentTextDraft("{\"de\":\"Entwurf Zustimmung\"}");
    inline.setDppDraftSavedAt(LocalDateTime.of(2026, 12, 1, 9, 0));
    var referencing = topic(410L, 41L);
    referencing.setDpp(shared);
    var withoutOwnText = topic(420L, 42L);
    withoutOwnText.setContentDpp("{\"de\":\"Entwurf\"}");
    var notChosen = topic(430L, 43L);
    notChosen.setContentDpp("{\"de\":\"bleibt\"}");
    notChosen.setPublicationStatus(PublicationStatus.PUBLISHED);
    when(agencyTopicRepository.findAllByAgencyId(7L))
        .thenReturn(List.of(inline, referencing, withoutOwnText, notChosen));

    var result = service.publish(7L, LegalTextKind.DPP, "row:3");

    assertThat(result.releasedTopicIds()).containsExactly(40L, 41L);
    assertThat(inline.getContentDpp()).isNull();
    assertThat(inline.getConsentText()).isNull();
    assertThat(inline.getPublicationStatus()).isEqualTo(PublicationStatus.DRAFT);
    // Its pending draft of the replaced text goes too, or one publish would re-fork it (#1724).
    assertThat(inline.getContentDppDraft()).isNull();
    assertThat(inline.getConsentTextDraft()).isNull();
    assertThat(inline.getDppDraftSavedAt()).isNull();
    // ADR-014 amendment: the reference is dropped, the shared row itself is never written.
    assertThat(referencing.getDpp()).isNull();
    assertThat(shared.getContent()).isEqualTo("{\"de\":\"geteilt\"}");
    assertThat(shared.getPublicationStatus()).isEqualTo(PublicationStatus.PUBLISHED);
    // A Fachbereich without a published text of its own already inherits; its draft stays.
    assertThat(withoutOwnText.getContentDpp()).isEqualTo("{\"de\":\"Entwurf\"}");
    assertThat(notChosen.getContentDpp()).isEqualTo("{\"de\":\"bleibt\"}");
    verify(legalTextVersionService)
        .supersedeCurrent(LegalTextLevel.DEPARTMENT, 400L, LegalTextKind.DPP);
    verify(legalTextVersionService)
        .supersedeCurrent(LegalTextLevel.DEPARTMENT, 410L, LegalTextKind.DPP);
    verify(legalTextVersionService, never())
        .supersedeCurrent(eq(LegalTextLevel.DEPARTMENT), eq(420L), any());
    verify(legalTextVersionService, never())
        .supersedeCurrent(eq(LegalTextLevel.SHARED), any(), any());
    verify(agencyTopicRepository, never()).save(notChosen);
  }

  @Test
  void anImprintNeverTouchesTheConsentSentence() {
    givenDraft(LegalTextKind.IMPRINT, 5L, "40");
    var own = topic(400L, 40L);
    own.setContentImprint("{\"de\":\"eigen\"}");
    own.setPublicationStatusImprint(PublicationStatus.PUBLISHED);
    own.setContentDpp("{\"de\":\"dpp bleibt\"}");
    own.setConsentText("{\"de\":\"bleibt\"}");
    own.setPublicationStatus(PublicationStatus.PUBLISHED);
    when(agencyTopicRepository.findAllByAgencyId(7L)).thenReturn(List.of(own));

    service.publish(7L, LegalTextKind.IMPRINT, "row:3");

    assertThat(agency.getContentImprint()).isEqualTo(TEMPLATE);
    assertThat(agency.getConsentText()).isEqualTo("{\"de\":\"alte Zustimmung\"}");
    assertThat(own.getContentImprint()).isNull();
    assertThat(own.getPublicationStatusImprint()).isEqualTo(PublicationStatus.DRAFT);
    assertThat(own.getContentDpp()).isEqualTo("{\"de\":\"dpp bleibt\"}");
    assertThat(own.getConsentText()).isEqualTo("{\"de\":\"bleibt\"}");
    verify(legalTextVersionService)
        .recordPublication(LegalTextLevel.AGENCY, 7L, LegalTextKind.IMPRINT, 1L, TEMPLATE, null);
  }

  @Test
  void aStaleRevisionPublishesNothing() {
    givenDraft(LegalTextKind.DPP, 5L, "40");

    assertThatThrownBy(() -> service.publish(7L, LegalTextKind.DPP, "row:2"))
        .isInstanceOf(ConflictException.class);

    assertThat(agency.getContentDpp()).isEqualTo("{\"de\":\"<p>alt</p>\"}");
    verify(agencyRepository, never()).save(any());
    verify(draftRepository, never()).delete(any(AgencyLegalDraft.class));
  }

  @Test
  void aMissingDraftConflictsAndAMissingRevisionIsRejected() {
    when(draftRepository.findLockedByAgencyIdAndKind(7L, LegalTextKind.DPP))
        .thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.publish(7L, LegalTextKind.DPP, "row:3"))
        .isInstanceOf(ConflictException.class);
    assertThatThrownBy(() -> service.publish(7L, LegalTextKind.DPP, " "))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  void ownershipAndTenantAreCheckedFirst() {
    givenDraft(LegalTextKind.DPP, null, null);

    service.publish(7L, LegalTextKind.DPP, "row:3");

    verify(accessGuard).assertRestrictedAdminOwnsAgency(7L);
    verify(accessGuard).assertCallerTenantMatches(agency);
  }

  private void givenDraft(LegalTextKind kind, Long originProposalId, String replaceTopicIds) {
    var draft =
        AgencyLegalDraft.builder()
            .rowId("row")
            .version(3L)
            .agencyId(7L)
            .kind(kind)
            .content(TEMPLATE)
            .consentText(kind == LegalTextKind.DPP ? TEMPLATE_CONSENT : null)
            .savedAt(LocalDateTime.now())
            .originProposalId(originProposalId)
            .replaceTopicIds(replaceTopicIds)
            .build();
    lenient()
        .when(draftRepository.findLockedByAgencyIdAndKind(7L, kind))
        .thenReturn(Optional.of(draft));
  }

  private AgencyTopic topic(Long id, Long topicId) {
    var topic = AgencyTopic.builder().id(id).topicId(topicId).agency(agency).build();
    topic.setPublicationStatus(PublicationStatus.DRAFT);
    topic.setPublicationStatusImprint(PublicationStatus.DRAFT);
    return topic;
  }
}
