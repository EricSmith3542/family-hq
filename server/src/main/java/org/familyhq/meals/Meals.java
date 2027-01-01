package org.familyhq.meals;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.familyhq.ai.Ai.Food;
import org.familyhq.meals.MealsController.NewStock;
import org.familyhq.meals.MealsController.RecipeDetails;
import org.familyhq.meals.MealsController.StockDetails;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Food in stock, and recipes. Entries are shared unless marked private, and nothing here
 * touches one that the person cannot see. Conflicts follow decision 0004.
 */
@Service
class Meals {

	private static final String STOCK = """
			SELECT p.*, p.private_to IS NOT NULL AS is_private, p.removed_at IS NOT NULL AS is_removed,
				m.name AS added_by_name
			FROM pantry_item p JOIN household_member m ON m.id = p.added_by
			""";

	private static final String RECIPES = """
			SELECT r.*, m.name AS added_by_name
			FROM recipe r JOIN household_member m ON m.id = r.added_by
			""";

	private final JdbcClient jdbc;

	private final ObjectMapper json;

	Meals(JdbcClient jdbc, ObjectMapper json) {
		this.jdbc = jdbc;
		this.json = json;
	}

	List<PantryItem> stock(UUID memberId) {
		return jdbc.sql(STOCK + "WHERE p.removed_at IS NULL AND (p.private_to IS NULL OR p.private_to = ?) "
				+ "ORDER BY lower(p.name), p.added_at, p.id")
				.param(memberId)
				.query(PantryItem.class)
				.list();
	}

	List<Recipe> recipes(UUID memberId) {
		return jdbc.sql(RECIPES + "WHERE r.deleted_at IS NULL AND (r.private_to IS NULL OR r.private_to = ?) "
				+ "ORDER BY lower(r.title), r.created_at, r.id")
				.param(memberId)
				.query(this::readRecipe)
				.list();
	}

	/**
	 * Adding one whose id is taken does nothing, so that sending a batch again has no effect.
	 * The answer is the same whoever's it is, so that it reveals nothing.
	 */
	@Transactional
	public void addStock(UUID memberId, List<NewStock> items, boolean isPrivate) {
		for (NewStock item : items) {
			jdbc.sql("""
					INSERT INTO pantry_item (id, name, quantity, private_to, added_by)
					VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
					""")
					.params(item.id(), item.name().strip(), optional(item.quantity()),
							isPrivate ? memberId : null, memberId)
					.update();
		}
	}

	@Transactional
	public void editStock(UUID memberId, UUID id, int seenVersion, StockDetails details) {
		PantryItem old = findStock(memberId, id);
		requireSeen(old.isRemoved() ? old.version() - 1 : old.version(), seenVersion);
		// It can become shared, but never private. See decision 0005.
		jdbc.sql("""
				UPDATE pantry_item SET name = ?, quantity = ?, private_to = CASE WHEN ? THEN private_to END,
					removed_at = NULL, removed_by = NULL, version = version + 1
				WHERE id = ?
				""")
				.params(details.name().strip(), optional(details.quantity()), details.isPrivate(), id)
				.update();
	}

	@Transactional
	public void removeStock(UUID memberId, UUID id, int seenVersion) {
		PantryItem item = findStock(memberId, id);
		if (item.isRemoved()) {
			return;
		}
		requireSeen(item.version(), seenVersion);
		jdbc.sql("UPDATE pantry_item SET removed_at = now(), removed_by = ?, version = version + 1 WHERE id = ?")
				.params(memberId, id)
				.update();
	}

	/**
	 * Sending the same one again has no effect. Refused if their own was already added with
	 * other details, or has been deleted since, because nothing would be saved.
	 */
	@Transactional
	public void addRecipe(UUID memberId, UUID id, RecipeDetails details) {
		boolean added = jdbc.sql("""
				INSERT INTO recipe (id, title, ingredients, steps, private_to, added_by)
				VALUES (?, ?, ?::jsonb, ?, ?, ?) ON CONFLICT DO NOTHING
				""")
				.params(id, details.title().strip(), json.writeValueAsString(ingredients(details)),
						details.steps().strip(), details.isPrivate() ? memberId : null, memberId)
				.update() == 1;
		if (added) {
			return;
		}
		// Only their own is compared. A different answer about someone else's would reveal
		// that a private one exists.
		jdbc.sql(RECIPES + "WHERE r.id = ? AND r.added_by = ?")
				.params(id, memberId)
				.query(this::readRecipe)
				.optional()
				.filter(own -> own.isDeleted() || !hasDetails(own, details))
				.ifPresent(own -> {
					throw new ResponseStatusException(HttpStatus.CONFLICT);
				});
	}

	@Transactional
	public void editRecipe(UUID memberId, UUID id, int seenVersion, RecipeDetails details) {
		Recipe old = findRecipe(memberId, id);
		requireSeen(old.isDeleted() ? old.version() - 1 : old.version(), seenVersion);
		jdbc.sql("""
				UPDATE recipe SET title = ?, ingredients = ?::jsonb, steps = ?,
					private_to = CASE WHEN ? THEN private_to END,
					deleted_at = NULL, deleted_by = NULL, version = version + 1
				WHERE id = ?
				""")
				.params(details.title().strip(), json.writeValueAsString(ingredients(details)),
						details.steps().strip(), details.isPrivate(), id)
				.update();
	}

	@Transactional
	public void deleteRecipe(UUID memberId, UUID id, int seenVersion) {
		Recipe recipe = findRecipe(memberId, id);
		if (recipe.isDeleted()) {
			return;
		}
		requireSeen(recipe.version(), seenVersion);
		jdbc.sql("UPDATE recipe SET deleted_at = now(), deleted_by = ?, version = version + 1 WHERE id = ?")
				.params(memberId, id)
				.update();
	}

	/** Locks it, so that two people cannot change it at once. */
	private PantryItem findStock(UUID memberId, UUID id) {
		// Someone else's private one looks the same as one that does not exist.
		return jdbc.sql(STOCK + "WHERE p.id = ? AND (p.private_to IS NULL OR p.private_to = ?) FOR UPDATE OF p")
				.params(id, memberId)
				.query(PantryItem.class)
				.optional()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	private Recipe findRecipe(UUID memberId, UUID id) {
		return jdbc.sql(RECIPES + "WHERE r.id = ? AND (r.private_to IS NULL OR r.private_to = ?) FOR UPDATE OF r")
				.params(id, memberId)
				.query(this::readRecipe)
				.optional()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	private Recipe readRecipe(ResultSet row, int number) throws SQLException {
		return new Recipe(row.getObject("id", UUID.class), row.getString("title"),
				json.readValue(row.getString("ingredients"), new TypeReference<List<Food>>() {
				}), row.getString("steps"), row.getObject("private_to") != null, row.getString("added_by_name"),
				row.getObject("deleted_at") != null, row.getInt("version"));
	}

	private static boolean hasDetails(Recipe saved, RecipeDetails details) {
		return saved.title().equals(details.title().strip()) && saved.ingredients().equals(ingredients(details))
				&& saved.steps().equals(details.steps().strip()) && saved.isPrivate() == details.isPrivate();
	}

	private static List<Food> ingredients(RecipeDetails details) {
		return details.ingredients().stream()
				.map(one -> new Food(one.name().strip(), optional(one.quantity())))
				.toList();
	}

	/** Null when nothing was written. */
	private static String optional(String text) {
		return Objects.requireNonNullElse(text, "").isBlank() ? null : text.strip();
	}

	private static void requireSeen(int version, int seenVersion) {
		if (version != seenVersion) {
			throw new ResponseStatusException(HttpStatus.CONFLICT);
		}
	}

}
