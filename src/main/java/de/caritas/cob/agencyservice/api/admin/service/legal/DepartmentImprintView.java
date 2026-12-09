package de.caritas.cob.agencyservice.api.admin.service.legal;

import de.caritas.cob.agencyservice.api.repository.agencytopic.PublicationStatus;
import java.time.LocalDateTime;

/**
 * Read view of a department's (Fachbereich = agency × topic) imprint (Impressum), used to prefill
 * the admin editor. Same semantics as {@link DepartmentDataProtectionView}: {@code content} is the
 * pending draft when {@code hasDraft}, otherwise the stored text; {@code publicationStatus} is what
 * the public is served at this level.
 */
public record DepartmentImprintView(
    String content,
    PublicationStatus publicationStatus,
    boolean hasDraft,
    LocalDateTime draftSavedAt) {

  /** A view without a pending draft. */
  public DepartmentImprintView(String content, PublicationStatus publicationStatus) {
    this(content, publicationStatus, false, null);
  }
}
