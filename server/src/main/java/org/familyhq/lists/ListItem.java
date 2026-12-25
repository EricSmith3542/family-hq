package org.familyhq.lists;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;

/**
 * One entry on a household list. A null version means it has not been saved yet.
 */
record ListItem(@Id UUID id, String title, boolean done, Instant deletedAt, @Version Integer version) {

	static ListItem create(UUID id, String title) {
		return new ListItem(id, title, false, null, null);
	}

}
