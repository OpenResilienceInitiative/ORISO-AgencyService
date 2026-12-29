package de.caritas.cob.agencyservice.api.repository.casesharingchange;

import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.Repository;

/** Last seen effective case sharing model per centre (ORISO-UserService#2056). */
public interface AgencyCaseSharingStateRepository
    extends Repository<AgencyCaseSharingState, Long> {

  List<AgencyCaseSharingState> findAll();

  Optional<AgencyCaseSharingState> findById(Long agencyId);

  /** Insert, or overwrite the centre's row. */
  AgencyCaseSharingState save(AgencyCaseSharingState state);
}
