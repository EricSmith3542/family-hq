package org.familyhq.lists;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.relational.core.sql.LockMode;
import org.springframework.data.relational.repository.Lock;
import org.springframework.data.repository.Repository;

/**
 * Finds items and locks them until the current save finishes, so two devices saving at
 * once are handled one after the other.
 */
interface ListItemRepository extends Repository<ListItem, UUID> {

	@Lock(LockMode.PESSIMISTIC_WRITE)
	Optional<ListItem> findById(UUID id);

	@Lock(LockMode.PESSIMISTIC_WRITE)
	Optional<ListItem> findByCopyOfAndCopiedByAndCopiedFromVersion(UUID copyOf, UUID copiedBy, int copiedFromVersion);

}
