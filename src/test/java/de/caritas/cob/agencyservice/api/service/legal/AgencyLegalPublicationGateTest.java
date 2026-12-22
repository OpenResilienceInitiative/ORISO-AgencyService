package de.caritas.cob.agencyservice.api.service.legal;

import static de.caritas.cob.agencyservice.api.service.legal.AgencyLegalPublicationGate.CentreLegalText.CONSENT;
import static de.caritas.cob.agencyservice.api.service.legal.AgencyLegalPublicationGate.CentreLegalText.IMPRINT;
import static de.caritas.cob.agencyservice.api.service.legal.AgencyLegalPublicationGate.CentreLegalText.PRIVACY;
import static org.assertj.core.api.Assertions.assertThat;

import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopic;
import de.caritas.cob.agencyservice.api.repository.agencytopic.PublicationStatus;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalText;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** ORISO-Frontend#3068: a centre is only reachable with its own three published legal texts. */
class AgencyLegalPublicationGateTest {

  private static final String TEXT = "{\"de\":\"<p>Text</p>\"}";
  private static final String CONSENT_TEXT = "{\"de\":\"Ich stimme zu. {{legal_links}}\"}";

  private static Agency agency(String dpp, String imprint, String consent, AgencyTopic... topics) {
    var agency = Agency.builder().id(7L).name("Zentrum").consultingTypeId(1)
        .contentDpp(dpp).contentImprint(imprint).consentText(consent)
        .agencyTopics(List.of(topics)).build();
    for (AgencyTopic topic : topics) {
      topic.setAgency(agency);
    }
    return agency;
  }

  private static AgencyTopic topic(long id) {
    return AgencyTopic.builder().topicId(id).build();
  }

  private static AgencyTopic publishedTopic(long id) {
    return AgencyTopic.builder().topicId(id).contentDpp(TEXT).consentText(CONSENT_TEXT)
        .publicationStatus(PublicationStatus.PUBLISHED).contentImprint(TEXT)
        .publicationStatusImprint(PublicationStatus.PUBLISHED).build();
  }

  @Test
  void isReleased_Should_beTrue_When_allThreeCentreTextsExist() {
    var agency = agency(TEXT, TEXT, CONSENT_TEXT, topic(1));

    assertThat(AgencyLegalPublicationGate.isReleased(agency)).isTrue();
    assertThat(AgencyLegalPublicationGate.missingTexts(agency)).isEmpty();
    assertThat(AgencyLegalPublicationGate.blockedTopicIds(agency)).isEmpty();
  }

  @Test
  void isReleased_Should_beFalse_When_anySingleTextIsMissing() {
    var noPrivacy = agency(null, TEXT, CONSENT_TEXT, topic(1));
    var noImprint = agency(TEXT, null, CONSENT_TEXT, topic(1));
    var noConsent = agency(TEXT, TEXT, null, topic(1));

    assertThat(AgencyLegalPublicationGate.isReleased(noPrivacy)).isFalse();
    // The consent sentence is a field of the privacy policy: without the policy it is not in force.
    assertThat(AgencyLegalPublicationGate.missingTexts(noPrivacy))
        .containsExactly(PRIVACY, CONSENT);
    assertThat(AgencyLegalPublicationGate.isReleased(noImprint)).isFalse();
    assertThat(AgencyLegalPublicationGate.missingTexts(noImprint)).containsExactly(IMPRINT);
    assertThat(AgencyLegalPublicationGate.isReleased(noConsent)).isFalse();
    assertThat(AgencyLegalPublicationGate.missingTexts(noConsent)).containsExactly(CONSENT);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "{}", "{\"de\":\"\"}", "{\"de\":\"<p>&nbsp;</p>\"}",
      "{\"de\":\"<p>{{legal_links}}</p>\"}", "{\"de\":\"{{ legal_links }}\"}"})
  void isReleased_Should_beFalse_When_theConsentCarriesNoWording(String consent) {
    assertThat(AgencyLegalPublicationGate.isReleased(agency(TEXT, TEXT, consent, topic(1))))
        .isFalse();
  }

  @Test
  void isReleased_Should_ignoreDrafts() {
    var draft = publishedTopic(1);
    draft.setPublicationStatus(PublicationStatus.DRAFT);

    var agency = agency(null, null, null, draft);

    assertThat(AgencyLegalPublicationGate.isReleased(agency)).isFalse();
    assertThat(AgencyLegalPublicationGate.missingTexts(agency)).containsExactly(PRIVACY, CONSENT);
  }

  @Test
  void isReleased_Should_beDecidedPerTopic_When_onlyOneTopicPublished() {
    var agency = agency(null, null, null, publishedTopic(1), topic(2));

    assertThat(AgencyLegalPublicationGate.isReleased(agency)).isTrue();
    assertThat(AgencyLegalPublicationGate.isReleasedForTopic(agency, 1L)).isTrue();
    assertThat(AgencyLegalPublicationGate.isReleasedForTopic(agency, 2L)).isFalse();
    assertThat(AgencyLegalPublicationGate.isReleasedForTopic(agency, 3L)).isFalse();
    assertThat(AgencyLegalPublicationGate.blockedTopicIds(agency)).containsExactly(2L);
    assertThat(AgencyLegalPublicationGate.missingTexts(agency))
        .containsExactly(PRIVACY, IMPRINT, CONSENT);
  }

  @Test
  void isReleased_Should_readTheConsentOfThePolicyInForce_When_theTopicReplacesTheAgencyPolicy() {
    var ownPolicyWithoutConsent = AgencyTopic.builder().topicId(1L).contentDpp(TEXT)
        .publicationStatus(PublicationStatus.PUBLISHED).build();

    var agency = agency(TEXT, TEXT, CONSENT_TEXT, ownPolicyWithoutConsent);

    assertThat(AgencyLegalPublicationGate.missingTexts(agency)).containsExactly(CONSENT);
  }

  @Test
  void isReleased_Should_acceptAPublishedSharedText() {
    var topic = AgencyTopic.builder().topicId(1L)
        .dpp(LegalText.builder().content(TEXT).consentText(CONSENT_TEXT)
            .publicationStatus(PublicationStatus.PUBLISHED).build())
        .imprint(LegalText.builder().content(TEXT)
            .publicationStatus(PublicationStatus.PUBLISHED).build())
        .build();

    assertThat(AgencyLegalPublicationGate.isReleased(agency(null, null, null, topic))).isTrue();
  }

  @Test
  void isReleased_Should_lookAtTheAgencyTexts_When_theAgencyHasNoTopic() {
    assertThat(AgencyLegalPublicationGate.isReleased(agency(TEXT, TEXT, CONSENT_TEXT))).isTrue();
    assertThat(AgencyLegalPublicationGate.isReleased(agency(TEXT, TEXT, null))).isFalse();
  }
}
