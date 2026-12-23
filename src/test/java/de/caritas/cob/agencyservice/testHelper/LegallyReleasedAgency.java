package de.caritas.cob.agencyservice.testHelper;

import de.caritas.cob.agencyservice.api.repository.agency.Agency;

/**
 * Starts an agency fixture with its own published privacy policy, imprint and consent text. Only
 * such a centre is offered to help-seekers (ORISO-Frontend#3068).
 */
public final class LegallyReleasedAgency {

  public static final String TEXT = "{\"de\":\"<p>Text</p>\"}";

  private LegallyReleasedAgency() {
  }

  public static Agency.AgencyBuilder builder() {
    return Agency.builder().contentDpp(TEXT).contentImprint(TEXT).consentText(TEXT);
  }
}
