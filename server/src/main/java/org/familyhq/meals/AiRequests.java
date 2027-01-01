package org.familyhq.meals;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.familyhq.ai.Ai;
import org.familyhq.ai.Ai.Food;
import org.familyhq.ai.Ai.RecipeIdea;
import org.familyhq.ai.AiFailed;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Everything that costs money: reading receipts and suggesting recipes, with a limit for
 * each person. No database transaction is open while waiting for the answer.
 */
@Service
class AiRequests {

	static final int DAILY_LIMIT = 30;

	private static final Logger log = LoggerFactory.getLogger(AiRequests.class);

	private final Ai ai;

	private final Meals meals;

	private final JdbcClient jdbc;

	private final TransactionTemplate transaction;

	/** Each person's latest ideas, kept until the server stops. */
	private final Map<UUID, Ideas> latest = new ConcurrentHashMap<>();

	private final Map<UUID, Object> locks = new ConcurrentHashMap<>();

	AiRequests(Ai ai, Meals meals, JdbcClient jdbc, TransactionTemplate transaction) {
		this.ai = ai;
		this.meals = meals;
		this.jdbc = jdbc;
		this.transaction = transaction;
	}

	private record Ideas(List<String> stock, List<RecipeIdea> recipes) {
	}

	private interface Question<T> {

		T ask() throws AiFailed;

	}

	boolean isSetUp() {
		return ai.ready();
	}

	List<Food> readReceipt(UUID memberId, byte[] image) {
		requireSetUp();
		return ask(memberId, () -> ai.readReceipt(image));
	}

	/**
	 * The same ideas as last time, unless this person's stock has changed or they want new
	 * ones. One at a time for each person, so that opening the screen twice asks once.
	 */
	List<RecipeIdea> ideas(UUID memberId, boolean fresh) {
		requireSetUp();
		synchronized (locks.computeIfAbsent(memberId, id -> new Object())) {
			// Only what this person can see, and only the names.
			List<String> stock = meals.stock(memberId).stream()
					.map(PantryItem::name)
					.distinct()
					.sorted()
					.toList();
			if (stock.isEmpty()) {
				return List.of();
			}
			Ideas last = latest.get(memberId);
			if (!fresh && last != null && last.stock().equals(stock)) {
				return last.recipes();
			}
			List<RecipeIdea> recipes = ask(memberId, () -> ai.suggestRecipes(stock));
			latest.put(memberId, new Ideas(stock, recipes));
			return recipes;
		}
	}

	private <T> T ask(UUID memberId, Question<T> question) {
		transaction.executeWithoutResult(status -> count(memberId));
		try {
			return question.ask();
		}
		catch (AiFailed ex) {
			log.warn(ex.getMessage());
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
		}
	}

	private void requireSetUp() {
		if (!ai.ready()) {
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
		}
	}

	/** Counted before asking, because a failed request can cost money too. */
	private void count(UUID memberId) {
		// So that two requests at once cannot both take the last place.
		jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")
				.param("ai_use " + memberId)
				.query((row, number) -> 0)
				.single();
		jdbc.sql("DELETE FROM ai_use WHERE member_id = ? AND used_at <= now() - interval '24 hours'")
				.param(memberId)
				.update();
		int used = jdbc.sql("SELECT count(*) FROM ai_use WHERE member_id = ?")
				.param(memberId)
				.query(Integer.class)
				.single();
		if (used >= DAILY_LIMIT) {
			throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
		}
		jdbc.sql("INSERT INTO ai_use (member_id) VALUES (?)").param(memberId).update();
	}

}
