package de.caritas.cob.agencyservice.api.admin.service.legal;

import de.caritas.cob.agencyservice.api.repository.agencytopic.PublicationStatus;
import java.time.LocalDateTime;

/**
 * Read view of a department's (Fachbereich = agency × topic) data privacy policy, used to prefill
 * the admin editor.
 *
 * <p>{@code content} and {@code consentText} are what the editor should open on: the pending draft
 * when there is one ({@code hasDraft}), otherwise the stored text. Both are JSON language maps and
 * may be {@code null} if never authored; a {@code null} consent means the platform default
 * applies (ADR-021 decision 4). {@code publicationStatus} keeps answering what the public is
 * served at this level, so a published policy with a pending draft stays {@code PUBLISHED}
 * (ORISO-Admin#1724). {@code draftSavedAt} is set only together with {@code hasDraft}.
 */
public record DepartmentDataProtectionView(
    String content,
    String consentText,
    PublicationStatus publicationStatus,
    boolean hasDraft,
    LocalDateTime draftSavedAt) {

  /** A view without a pending draft. */
  public DepartmentDataProtectionView(
      String content, String consentText, PublicationStatus publicationStatus) {
    this(content, consentText, publicationStatus, false, null);
  }
}
