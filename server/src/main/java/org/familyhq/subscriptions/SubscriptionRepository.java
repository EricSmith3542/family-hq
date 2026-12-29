package org.familyhq.subscriptions;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jdbc.repository.query.Query;
import org.springframework.data.relational.core.sql.LockMode;
import org.springframework.data.relational.repository.Lock;
import org.springframework.data.repository.Repository;

/** Finds subscriptions, and locks the ones that are about to change. */
interface SubscriptionRepository extends Repository<Subscription, UUID> {

	@Lock(LockMode.PESSIMISTIC_WRITE)
	Optional<Subscription> findById(UUID id);

	@Query("SELECT * FROM subscription WHERE owner_id = :ownerId AND lower(name) = lower(:name) FOR UPDATE")
	Optional<Subscription> findByName(UUID ownerId, String name);

	@Query("SELECT name FROM subscription WHERE owner_id = :ownerId ORDER BY name")
	List<String> findNames(UUID ownerId);

}
