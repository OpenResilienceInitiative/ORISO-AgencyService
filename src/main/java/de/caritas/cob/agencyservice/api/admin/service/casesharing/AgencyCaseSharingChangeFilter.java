package de.caritas.cob.agencyservice.api.admin.service.casesharing;

import de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeSource;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * Optional filters of the case sharing change log (ORISO-Admin#1368). Each one only narrows the
 * caller's scope; none of them can widen it.
 *
 * @param agencyId only changes of this agency
 * @param tenantId only changes of this tenant (Träger)
 * @param from only changes saved at or after this instant (inclusive)
 * @param to only changes saved before this instant (exclusive)
 * @param source only changes of this kind
 */
public record AgencyCaseSharingChangeFilter(
    Long agencyId,
    Long tenantId,
    OffsetDateTime from,
    OffsetDateTime to,
    AgencyCaseSharingChangeSource source) {

  /** No filter: the caller's whole scope. */
  public static AgencyCaseSharingChangeFilter none() {
    return new AgencyCaseSharingChangeFilter(null, null, null, null, null);
  }

  /** {@code changed_at} is stored as UTC without offset. */
  LocalDateTime fromUtc() {
    return toUtc(from);
  }

  LocalDateTime toUtc() {
    return toUtc(to);
  }

  private static LocalDateTime toUtc(OffsetDateTime instant) {
    return instant == null ? null : instant.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
  }
}
