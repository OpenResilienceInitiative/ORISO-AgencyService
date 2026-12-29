package de.caritas.cob.agencyservice.api.service;

import de.caritas.cob.agencyservice.api.exception.httpresponses.NotFoundException;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopic;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopicRepository;
import de.caritas.cob.agencyservice.api.service.legal.LegalTextInheritanceResolver;
import de.caritas.cob.agencyservice.api.service.legal.PublicLegalTextRenderer;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Public (unauthenticated) read side of the department's (Fachbereich = agency × topic) legal
 * texts: what a help-seeker is shown before and at Gate 2.
 *
 * <p>Since ADR-021 decision 9 the resolution is not this class's own logic any more — it delegates
 * to {@link LegalTextInheritanceResolver}, which walks the ladder department → agency → Träger →
 * platform operator in one place. Of that answer this class serves only the two centre levels
 * (ORISO-Frontend#3068): a help-seeker is never shown a Träger or platform text as the centre's.
 *
 * <p>A draft or never-authored Fachbereich text still resolves to the agency-wide one rather than
 * to nothing — a draft is a provisional working basis, never a document shown to clients.
 */
@Service
@RequiredArgsConstructor
public class DepartmentLegalService {

  private final @NonNull AgencyTopicRepository agencyTopicRepository;
  private final @NonNull LegalTextInheritanceResolver legalTextInheritanceResolver;
  private final @NonNull PublicLegalTextRenderer publicLegalTextRenderer;

  /**
   * Loads the legal texts the centre published for the department, at the Fachbereich or the
   * Beratungsstelle level. A text of the Träger or the platform operator is never served as the
   * centre's (ORISO-Frontend#3068): the answer is then empty with level {@code NONE}.
   *
   * @throws NotFoundException when the (agency, topic) pairing does not exist or the agency is
   *     deleted
   */
  @Transactional(readOnly = true)
  public DepartmentLegalView getPublishedDepartmentLegal(Long agencyId, Long topicId) {
    AgencyTopic department =
        agencyTopicRepository
            .findByAgency_IdAndTopicId(agencyId, topicId)
            .orElseThrow(NotFoundException::new);

    assertAgencyIsNotDeleted(department.getAgency());

    // ADR-021 decision 5: substitute what the server owns, leave {{legal_links}} for the client.
    return new DepartmentLegalView(
        publicLegalTextRenderer.render(
            legalTextInheritanceResolver.resolveDpp(department).centreTextOnly(), department),
        publicLegalTextRenderer.render(
            legalTextInheritanceResolver.resolveImprint(department).centreTextOnly(), department));
  }

  /**
   * Whether the centre published a data protection policy for the department, at the Fachbereich
   * or the Beratungsstelle level. A policy of the Träger or the platform does not count
   * (ORISO-Frontend#3068).
   *
   * <p>This is the flag the registration search reports as {@code hasPublishedDpp}. It used to be
   * computed from the department level alone while this service already fell back to the
   * agency-wide text, so a department could report {@code false} while {@code /legal} returned
   * content — the client then hid a document that existed.
   */
  @Transactional(readOnly = true)
  public boolean hasResolvableDpp(AgencyTopic department) {
    return legalTextInheritanceResolver.resolveDpp(department).centreTextOnly().isPresent();
  }

  private void assertAgencyIsNotDeleted(Agency agency) {
    if (agency == null || agency.getDeleteDate() != null) {
      throw new NotFoundException();
    }
  }
}
