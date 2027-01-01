package org.familyhq.meals;

import java.util.UUID;

/**
 * Some food in the house.
 *
 * @param quantity free text, or null
 * @param isPrivate whether only the person who added it can see it
 */
record PantryItem(UUID id, String name, String quantity, boolean isPrivate, UUID addedBy, String addedByName,
		boolean isRemoved, int version) {
}
