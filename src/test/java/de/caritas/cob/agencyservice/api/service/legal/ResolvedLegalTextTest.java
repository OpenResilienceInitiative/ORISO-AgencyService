package de.caritas.cob.agencyservice.api.service.legal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** ORISO-Frontend#3068: which levels may be shown to a help-seeker as "the centre's" text. */
class ResolvedLegalTextTest {

  @ParameterizedTest
  @EnumSource(
      value = LegalTextSourceLevel.class,
      names = {"DEPARTMENT", "AGENCY"})
  void centreTextOnly_Should_keepATextTheCentrePublished(LegalTextSourceLevel centreLevel) {
    var text = new ResolvedLegalText("{\"de\":\"<p>Text</p>\"}", "{\"de\":\"Satz\"}", centreLevel, 5L);

    assertThat(text.centreTextOnly()).isSameAs(text);
  }

  @ParameterizedTest
  @EnumSource(
      value = LegalTextSourceLevel.class,
      names = {"TENANT", "PLATFORM", "NONE"})
  void centreTextOnly_Should_dropATextFromAboveTheCentre(LegalTextSourceLevel otherLevel) {
    var text = new ResolvedLegalText("{\"de\":\"<p>Text</p>\"}", null, otherLevel, null);

    assertThat(text.centreTextOnly()).isEqualTo(ResolvedLegalText.none());
    assertThat(text.centreTextOnly().isPresent()).isFalse();
  }
}
