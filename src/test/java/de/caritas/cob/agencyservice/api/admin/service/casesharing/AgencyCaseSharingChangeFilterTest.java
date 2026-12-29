package de.caritas.cob.agencyservice.api.admin.service.casesharing;

import static de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeSource.AGENCY_CREATED;
import static de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeSource.AGENCY_TYPE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.caritas.cob.agencyservice.api.exception.httpresponses.BadRequestException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * ORISO-Admin#1368: the same filter rules as the UserService admin logs (AdminLogFilter), so one
 * Admin filter bar works for every log.
 */
class AgencyCaseSharingChangeFilterTest {

  @Test
  void plainDates_Should_BeWholeEuropeBerlinDays_WithToInclusive() {
    var winter = AgencyCaseSharingChangeFilter.of("2026-11-20", "2026-11-20", null, null, null);
    assertThat(winter.fromUtc()).isEqualTo(LocalDateTime.of(2026, 11, 19, 23, 0));
    assertThat(winter.toUtcExclusive()).isEqualTo(LocalDateTime.of(2026, 11, 20, 23, 0));

    var summer = AgencyCaseSharingChangeFilter.of("2026-07-01", "2026-07-01", null, null, null);
    assertThat(summer.fromUtc()).isEqualTo(LocalDateTime.of(2026, 6, 30, 22, 0));
    assertThat(summer.toUtcExclusive()).isEqualTo(LocalDateTime.of(2026, 7, 1, 22, 0));
  }

  @Test
  void instants_Should_BeExact_WithToInclusiveToTheSecond() {
    var filter = AgencyCaseSharingChangeFilter.of(
        "2026-11-20T10:30:00+01:00", " 2026-11-20T13:00:00.400Z ", null, null, null);

    assertThat(filter.fromUtc()).isEqualTo(LocalDateTime.of(2026, 11, 20, 9, 30));
    assertThat(filter.toUtcExclusive()).isEqualTo(LocalDateTime.of(2026, 11, 20, 13, 0, 1));
  }

  @Test
  void blankBounds_Should_BeOpen() {
    var filter = AgencyCaseSharingChangeFilter.of(" ", null, 3L, 7L, List.of());

    assertThat(filter.fromUtc()).isNull();
    assertThat(filter.toUtcExclusive()).isNull();
    assertThat(filter.tenantId()).isEqualTo(3L);
    assertThat(filter.agencyId()).isEqualTo(7L);
    assertThat(filter.sources()).isEmpty();
  }

  @Test
  void invertedWindow_Should_BeRejected() {
    assertThatThrownBy(
            () -> AgencyCaseSharingChangeFilter.of("2026-11-21", "2026-11-20", null, null, null))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> AgencyCaseSharingChangeFilter.of(
            "2026-11-20T12:00:01Z", "2026-11-20T12:00:00Z", null, null, null))
        .isInstanceOf(BadRequestException.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"yesterday", "2026-13-01", "2026-11-20T10:00:00", "1969-12-31",
      "10000-01-01", "+10000-01-01", "0001-01-01T00:00:00Z", "+999999999-12-31T23:59:59-18:00",
      "-999999999-01-01T00:00:00+18:00", "9999-12-31T23:59:59-18:00"})
  void unreadableOrOutOfRangeDates_Should_BeRejected(String value) {
    assertThatThrownBy(() -> AgencyCaseSharingChangeFilter.of(value, null, null, null, null))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> AgencyCaseSharingChangeFilter.of(null, value, null, null, null))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  void lastSupportedDay_Should_BeAccepted() {
    var filter = AgencyCaseSharingChangeFilter.of("1970-01-02", "9999-12-30", null, null, null);

    assertThat(filter.fromUtc()).isNotNull();
    assertThat(filter.toUtcExclusive()).isNotNull();
  }

  @Test
  void types_Should_BeMultiValuedCommaSeparatedAndCaseInsensitive() {
    var filter = AgencyCaseSharingChangeFilter.of(
        null, null, null, null, List.of("agency_type, Agency_Created", "AGENCY_TYPE", " "));

    assertThat(filter.sources()).isEqualTo(Set.of(AGENCY_TYPE, AGENCY_CREATED));
  }

  @Test
  void unknownType_Should_BeRejected() {
    assertThatThrownBy(
            () -> AgencyCaseSharingChangeFilter.of(null, null, null, null, List.of("LOGIN")))
        .isInstanceOf(BadRequestException.class);
  }

  /** ORISO-UserService#2056. */
  @Test
  void parentPolicy_Should_BeAnAllowedType() {
    var filter =
        AgencyCaseSharingChangeFilter.of(null, null, null, null, List.of("parent_policy"));

    assertThat(filter.sources())
        .isEqualTo(
            Set.of(
                de.caritas.cob.agencyservice.api.repository.casesharingchange
                    .AgencyCaseSharingChangeSource.PARENT_POLICY));
  }
}
