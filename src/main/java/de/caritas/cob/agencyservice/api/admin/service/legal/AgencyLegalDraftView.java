package de.caritas.cob.agencyservice.api.admin.service.legal;

import de.caritas.cob.agencyservice.api.repository.legaltext.LegalTextKind;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Complete editable state returned to an authorised agency administrator. {@code originProposalId}
 * names the forwarded Träger template the draft was adopted from, if any; {@code replaceTopicIds}
 * the Fachbereiche whose own text publishing it replaces (ORISO-Admin#1724).
 */
public record AgencyLegalDraftView(
    LegalTextKind kind,
    Map<String, String> content,
    Map<String, String> consentText,
    String revision,
    LocalDateTime savedAt,
    Long originProposalId,
    List<Long> replaceTopicIds) {

  public AgencyLegalDraftView(
      LegalTextKind kind,
      Map<String, String> content,
      Map<String, String> consentText,
      String revision,
      LocalDateTime savedAt,
      Long originProposalId) {
    this(kind, content, consentText, revision, savedAt, originProposalId, List.of());
  }

  public AgencyLegalDraftView(
      LegalTextKind kind,
      Map<String, String> content,
      Map<String, String> consentText,
      String revision,
      LocalDateTime savedAt) {
    this(kind, content, consentText, revision, savedAt, null, List.of());
  }
}
