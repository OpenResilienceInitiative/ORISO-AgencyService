package de.caritas.cob.agencyservice.api.repository.casesharingchange;

import de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Last seen effective case sharing model per centre (ORISO-UserService#2056). */
public interface AgencyCaseSharingStateRepository
    extends Repository<AgencyCaseSharingState, Long> {

  List<AgencyCaseSharingState> findAll();

  /**
   * A locking read: it returns the row as last committed, also in a transaction that started
   * reading before another one inserted it.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select s from AgencyCaseSharingState s where s.agencyId = :agencyId")
  Optional<AgencyCaseSharingState> findLockedById(@Param("agencyId") Long agencyId);

  AgencyCaseSharingState save(AgencyCaseSharingState state);

  /**
   * Sets the centre's last seen model, inserting its row if there is none. The caller holds the
   * centre's row lock or is creating the centre, so nobody else writes this row meanwhile.
   */
  default void remember(Long agencyId, AgencyCaseSharingMode model) {
    var state = findLockedById(agencyId).orElse(null);
    if (state == null) {
      save(new AgencyCaseSharingState(agencyId, model));
    } else {
      state.seenWith(model);
      save(state);
    }
  }
}
