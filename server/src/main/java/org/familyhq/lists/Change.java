package org.familyhq.lists;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/**
 * One thing a person did on a device, possibly while offline.
 *
 * @param id unique to this change, so that sending it twice has no effect
 * @param targetId the item, or the notice when dismissing one
 * @param seenVersion the item version the device had when the person made the change
 * @param title the new title, or null if it did not change
 * @param done whether it is now ticked off, or null if that did not change
 * @param isPrivate for a new item, whether only this person may see it
 * @param share true when making a private item visible to everyone
 * @param fullItem the device's whole copy, used if the item no longer exists here
 */
record Change(@NotNull UUID id, @NotNull Type type, @NotNull UUID targetId, @PositiveOrZero int seenVersion,
		String title, Boolean done, Boolean isPrivate, Boolean share, FullItem fullItem) {

	enum Type {
		CREATE, EDIT, DELETE, RESTORE, DISMISS_NOTICE
	}

	record FullItem(String title, boolean done, boolean isPrivate) {
	}

}
