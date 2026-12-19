package de.caritas.cob.agencyservice.api.repository.casesharingchange;

/** Who saved a case sharing change (ORISO-Admin#1368). */
public enum AgencyCaseSharingChangeActorKind {
  /** A human admin; the display name may still be unknown. */
  PERSON,
  /** A technical or task account, or a background job without a request. */
  SYSTEM,
  /** Not known, e.g. a row written before the kind was recorded and without actor data. */
  UNKNOWN
}
