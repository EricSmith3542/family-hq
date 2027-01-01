package org.familyhq.meals;

import java.util.List;
import java.util.UUID;

import org.familyhq.ai.Ai.Food;

/** @param isPrivate whether only the person who added it can see it */
record Recipe(UUID id, String title, List<Food> ingredients, String steps, boolean isPrivate, String addedBy,
		boolean isDeleted, int version) {
}
