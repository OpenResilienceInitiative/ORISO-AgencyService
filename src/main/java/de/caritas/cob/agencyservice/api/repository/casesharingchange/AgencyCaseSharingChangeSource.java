package de.caritas.cob.agencyservice.api.repository.casesharingchange;

/** What changed a centre's effective case sharing model (ORISO-Frontend#2494). */
public enum AgencyCaseSharingChangeSource {
  /** The centre was created; the row holds the effective model it started with. */
  AGENCY_CREATED,
  /** The centre's own {@code settings.caseSharingMode} was changed in the agency settings. */
  AGENCY_SETTINGS,
  /**
   * The centre's {@code teamAgency} flag was changed via the agency type. Only in existing rows: the
   * flag no longer decides the model (ORISO-TenantService#374).
   */
  AGENCY_TYPE,
  /**
   * The centre was not touched: a rule of its Träger or of the platform changed (a choice, a new
   * requirement or a lifted one) and the centre's effective model followed
   * (ORISO-UserService#2056). Written by the system when it notices the change.
   */
  PARENT_POLICY
}
