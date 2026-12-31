package de.caritas.cob.agencyservice.api.admin.service.casesharing;

import de.caritas.cob.agencyservice.api.exception.httpresponses.BadRequestException;
import de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeSource;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Optional filters of the case sharing change log (ORISO-Admin#1368), with the same rules as the
 * UserService admin logs ({@code AdminLogFilter}) so one Admin filter bar serves every log:
 *
 * <ul>
 *   <li>A plain date ({@code 2026-11-20}) is a whole calendar day in Europe/Berlin; {@code from}
 *       starts at its 00:00, {@code to} includes the whole day.
 *   <li>An ISO-8601 instant with offset is exact; {@code to} is inclusive to the second.
 *   <li>{@code from} not before {@code to}, an unreadable value, or a value outside the years
 *       1970-9999 (in UTC) is a 400.
 *   <li>Types are repeatable and/or comma-separated, case-insensitive; an unknown one is a 400.
 * </ul>
 *
 * Every filter only narrows the caller's scope; none of them can widen it. {@code changed_at} is
 * stored as UTC without offset, so the bounds are UTC wall-clock values.
 *
 * @param fromUtc first stored time to keep, or null
 * @param toUtcExclusive first stored time no longer kept, or null
 * @param tenantId only changes of this tenant (Träger), or null
 * @param agencyId only changes of this agency, or null
 * @param sources only changes of these kinds; empty keeps all
 */
public record AgencyCaseSharingChangeFilter(
    LocalDateTime fromUtc,
    LocalDateTime toUtcExclusive,
    Long tenantId,
    Long agencyId,
    Set<AgencyCaseSharingChangeSource> sources) {

  /** The zone a plain date is read in. */
  public static final ZoneId ADMIN_ZONE = ZoneId.of("Europe/Berlin");

  private static final int MIN_YEAR = 1970;
  private static final int MAX_YEAR = 9999;

  public AgencyCaseSharingChangeFilter {
    sources = sources == null || sources.isEmpty()
        ? Set.of() : Set.copyOf(EnumSet.copyOf(sources));
  }

  /** No filter: the caller's whole scope. */
  public static AgencyCaseSharingChangeFilter none() {
    return new AgencyCaseSharingChangeFilter(null, null, null, null, Set.of());
  }

  /**
   * @throws BadRequestException for an unreadable or out-of-range date, {@code from} not before
   *     {@code to}, or an unknown type
   */
  public static AgencyCaseSharingChangeFilter of(String from, String to, Long tenantId,
      Long agencyId, Collection<String> types) {
    LocalDateTime start = isBlank(from) ? null : lowerBound(from.strip(), "from");
    LocalDateTime end = isBlank(to) ? null : upperBoundExclusive(to.strip(), "to");
    if (start != null && end != null && !start.isBefore(end)) {
      throw new BadRequestException("Log filter 'from' lies after 'to'");
    }
    return new AgencyCaseSharingChangeFilter(start, end, tenantId, agencyId, sourcesOf(types));
  }

  private static LocalDateTime lowerBound(String value, String name) {
    LocalDate day = tryDate(value, name);
    if (day != null) {
      return utc(day.atStartOfDay(ADMIN_ZONE).toInstant());
    }
    // Exact: changed_at keeps fractions of a second, so nothing is rounded here.
    return utc(instant(value, name));
  }

  private static LocalDateTime upperBoundExclusive(String value, String name) {
    LocalDate day = tryDate(value, name);
    if (day != null) {
      return utc(day.plusDays(1).atStartOfDay(ADMIN_ZONE).toInstant());
    }
    return utc(instant(value, name).truncatedTo(ChronoUnit.SECONDS).plusSeconds(1));
  }

  private static LocalDate tryDate(String value, String name) {
    LocalDate day;
    try {
      day = LocalDate.parse(value);
    } catch (DateTimeParseException notADate) {
      return null;
    }
    requireSupportedYear(day.getYear(), name);
    return day;
  }

  /** An instant whose UTC year lies in the supported range; anything else is a 400. */
  private static Instant instant(String value, String name) {
    Instant instant;
    int utcYear;
    try {
      instant = OffsetDateTime.parse(value).toInstant();
      utcYear = LocalDateTime.ofInstant(instant, ZoneOffset.UTC).getYear();
    } catch (DateTimeException unreadableOrOverflow) {
      throw new BadRequestException(
          "Log filter '" + name + "' must be an ISO date or an ISO instant with offset");
    }
    requireSupportedYear(utcYear, name);
    return instant;
  }

  private static void requireSupportedYear(int year, String name) {
    if (year < MIN_YEAR || year > MAX_YEAR) {
      throw outOfRange(name);
    }
  }

  /** Safe: every bound comes from a value within the supported years. */
  private static LocalDateTime utc(Instant instant) {
    return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static BadRequestException outOfRange(String name) {
    return new BadRequestException(
        "Log filter '" + name + "' must lie in the years " + MIN_YEAR + " to " + MAX_YEAR);
  }

  private static Set<AgencyCaseSharingChangeSource> sourcesOf(Collection<String> values) {
    if (values == null) {
      return Set.of();
    }
    var sources = EnumSet.noneOf(AgencyCaseSharingChangeSource.class);
    values.stream()
        .filter(Objects::nonNull)
        .flatMap(value -> Arrays.stream(value.split(",")))
        .map(String::strip)
        .filter(value -> !value.isEmpty())
        .forEach(value -> sources.add(source(value)));
    return sources;
  }

  /** Explicit mapping of the wire values; anything else is a 400. */
  private static AgencyCaseSharingChangeSource source(String value) {
    return switch (value.toUpperCase(Locale.ROOT)) {
      case "AGENCY_CREATED" -> AgencyCaseSharingChangeSource.AGENCY_CREATED;
      case "AGENCY_SETTINGS" -> AgencyCaseSharingChangeSource.AGENCY_SETTINGS;
      case "AGENCY_TYPE" -> AgencyCaseSharingChangeSource.AGENCY_TYPE;
      case "PARENT_POLICY" -> AgencyCaseSharingChangeSource.PARENT_POLICY;
      default -> throw new BadRequestException(
          "Unknown log type; allowed: AGENCY_CREATED, AGENCY_SETTINGS, AGENCY_TYPE,"
              + " PARENT_POLICY");
    };
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }
}
