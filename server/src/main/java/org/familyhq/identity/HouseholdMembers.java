package org.familyhq.identity;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.repository.Repository;

public interface HouseholdMembers extends Repository<HouseholdMember, UUID> {

	Optional<HouseholdMember> findById(UUID id);

	Optional<HouseholdMember> findByName(String name);

}
