package org.familyhq.requests;

import java.io.IOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.stream.Collectors;

import org.familyhq.notifications.Notification;
import org.familyhq.notifications.Notifications;
import org.familyhq.requests.FeatureRequest.Question;
import org.familyhq.requests.FeatureRequest.Round;
import org.familyhq.requests.FeatureRequest.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Passes people's requests to the bot, and its questions and results back. Everyone sees
 * every request, and anyone can answer or try again. No database lock is held while
 * waiting for GitHub.
 */
@Service
class FeatureRequests {

	private static final Logger log = LoggerFactory.getLogger(FeatureRequests.class);

	/** Then it counts as failed. With the usual delay between them, about 10 minutes. */
	static final int MAX_START_ATTEMPTS = 40;

	/** In 24 hours. The bot has a lower limit of its own, but the app should not rely on it. */
	static final int MAX_STARTS_PER_PERSON = 10;

	static final int MAX_STARTS = 20;

	/** After this many times, it builds without asking more. */
	static final int MAX_ROUNDS = 5;

	/** With the limits above, a whole conversation fits in the 65,535 characters GitHub accepts. */
	private static final int MAX_QUESTION_LENGTH = 500;

	private final JdbcClient jdbc;

	private final GitHubRuns runs;

	private final Notifications notifications;

	private final ObjectMapper json;

	private final TransactionTemplate transaction;

	FeatureRequests(JdbcClient jdbc, GitHubRuns runs, Notifications notifications, ObjectMapper json,
			TransactionTemplate transaction) {
		this.jdbc = jdbc;
		this.runs = runs;
		this.notifications = notifications;
		this.json = json;
		this.transaction = transaction;
	}

	/** Newest first. */
	@Transactional(readOnly = true)
	public List<FeatureRequest> all() {
		Map<UUID, List<Round>> rounds = jdbc
				.sql("SELECT request_id, number, questions, answer FROM feature_request_round ORDER BY number")
				.query((row, number) -> Map.entry(row.getObject("request_id", UUID.class), readRound(row)))
				.list()
				.stream()
				.collect(Collectors.groupingBy(Map.Entry::getKey,
						Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
		return jdbc.sql("""
				SELECT r.*, m.name AS added_by_name
				FROM feature_request r JOIN household_member m ON m.id = r.added_by
				ORDER BY r.created_at DESC, r.id
				""").query((row, number) -> {
			UUID id = row.getObject("id", UUID.class);
			long runId = row.getLong("run_id");
			return new FeatureRequest(id, row.getString("request"), row.getString("added_by_name"),
					row.getObject("created_at", OffsetDateTime.class).toInstant(),
					Status.valueOf(row.getString("status")), row.getString("title"), row.getString("plan"),
					row.getString("pull_request"), runId == 0 ? null : runs.urlOf(runId), row.getString("failure"),
					row.getString("failure_detail"), rounds.getOrDefault(id, List.of()));
		}).list();
	}

	private Round readRound(ResultSet row) throws SQLException {
		return new Round(row.getInt("number"), json.readValue(row.getString("questions"), new TypeReference<>() {
		}), row.getString("answer"));
	}

	/** Sending the same one again has no effect. */
	@Transactional
	public void add(UUID memberId, UUID id, String request, boolean skipQuestions) {
		requireSetUp();
		boolean added = jdbc.sql("INSERT INTO feature_request (id, added_by, request, skip_questions) "
				+ "VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING")
				.params(id, memberId, request, skipQuestions)
				.update() == 1;
		if (added) {
			countStart(memberId);
		}
	}

	/**
	 * Continues after questions. Refused if someone else already did, or if these are no
	 * longer the latest questions.
	 *
	 * @param answer null to start without answering
	 * @param startNow whether to build it without asking anything more
	 */
	@Transactional
	public void answer(UUID memberId, UUID id, int round, String answer, boolean startNow) {
		requireSetUp();
		requireChanged(startAgain(id, Status.QUESTIONS, startNow || round >= MAX_ROUNDS));
		requireChanged(jdbc.sql("""
				UPDATE feature_request_round SET answer = ?
				WHERE request_id = ? AND number = ?
					AND number = (SELECT max(number) FROM feature_request_round WHERE request_id = ?)
				""").params(answer, id, round, id).update());
		countStart(memberId);
	}

	/** Runs a failed one again. Refused if someone else already did. */
	@Transactional
	public void retry(UUID memberId, UUID id) {
		requireSetUp();
		requireChanged(startAgain(id, Status.FAILED, false));
		countStart(memberId);
	}

	/** Refused, which undoes the rest, when too many were started in the last 24 hours. */
	private void countStart(UUID memberId) {
		boolean allowed = jdbc.sql("""
				SELECT count(*) < ? AND count(*) FILTER (WHERE member_id = ?) < ?
				FROM feature_request_start WHERE started_at > now() - interval '24 hours'
				""").params(MAX_STARTS, memberId, MAX_STARTS_PER_PERSON).query(Boolean.class).single();
		if (!allowed) {
			throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
		}
		jdbc.sql("INSERT INTO feature_request_start (member_id) VALUES (?)").param(memberId).update();
	}

	private int startAgain(UUID id, Status from, boolean skipQuestions) {
		return jdbc.sql("""
				UPDATE feature_request
				SET status = 'STARTING', skip_questions = skip_questions OR ?, run_key = gen_random_uuid(),
					start_attempts = 0, run_id = NULL, failure = NULL, failure_detail = NULL
				WHERE id = ? AND status = ?
				""").params(skipQuestions, id, from.name()).update();
	}

	private void requireSetUp() {
		if (!runs.isSetUp()) {
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
		}
	}

	private static void requireChanged(int rows) {
		if (rows != 1) {
			throw new ResponseStatusException(HttpStatus.CONFLICT);
		}
	}

	record Active(UUID id, UUID runKey, String request, boolean skipQuestions, Status status,
			int startAttempts, Long runId) {
	}

	/** Starts the ones that are waiting, and collects the results of the ones that finished. */
	@Scheduled(fixedDelayString = "${family-hq.requests.check-every}")
	public void check() {
		if (!runs.isSetUp()) {
			return;
		}
		List<Active> active = jdbc.sql("""
				SELECT id, run_key, request, skip_questions, status, start_attempts, run_id FROM feature_request
				WHERE status IN ('STARTING', 'RUNNING') ORDER BY created_at
				""").query(Active.class).list();
		for (Active one : active) {
			try {
				if (one.status() == Status.STARTING) {
					start(one);
				}
				else {
					runs.result(one.runId()).ifPresent(result -> finish(one, result));
				}
			}
			catch (GitHubRuns.Refused ex) {
				log.warn("GitHub refused feature request {}: {}", one.id(), ex.getMessage());
				finish(one, RunResult.failed("github"));
			}
			catch (IOException ex) {
				log.warn("Will try feature request {} again: {}", one.id(), ex.toString());
			}
			catch (RuntimeException ex) {
				// One that fails must not stop the others.
				log.warn("Could not check feature request {}: {}", one.id(), ex.getClass().getName());
			}
		}
	}

	private void start(Active one) throws IOException, GitHubRuns.Refused {
		if (one.startAttempts() >= MAX_START_ATTEMPTS) {
			finish(one, RunResult.failed("unreachable"));
			return;
		}
		// Counted first, so that a crash halfway cannot start it twice.
		jdbc.sql("UPDATE feature_request SET start_attempts = start_attempts + 1 WHERE run_key = ?")
				.param(one.runKey())
				.update();
		// After the first attempt, it may have started although the answer was lost.
		OptionalLong runId = one.startAttempts() == 0 ? OptionalLong.empty() : runs.find(one.runKey());
		if (runId.isEmpty()) {
			runId = runs.start(one.runKey(), conversation(one), one.skipQuestions());
		}
		if (runId.isPresent()) {
			jdbc.sql("UPDATE feature_request SET status = 'RUNNING', run_id = ? WHERE run_key = ? AND status = 'STARTING'")
					.params(runId.getAsLong(), one.runKey())
					.update();
		}
	}

	/** Everything said so far. The bot remembers nothing between runs. */
	private String conversation(Active one) {
		StringBuilder text = new StringBuilder(one.request());
		List<Round> rounds = jdbc
				.sql("SELECT number, questions, answer FROM feature_request_round WHERE request_id = ? ORDER BY number")
				.param(one.id())
				.query((row, number) -> readRound(row))
				.list();
		for (Round round : rounds) {
			text.append("\n\n## You asked\n");
			for (Question question : round.questions()) {
				text.append("\n- ").append(question.question()).append(" (Without an answer: ")
						.append(question.assumption()).append(")");
			}
			text.append("\n\n## They answered\n\n")
					.append(round.answer() == null ? "Nothing. Use your assumptions." : round.answer());
		}
		return text.toString();
	}

	private void finish(Active one, RunResult result) {
		Status status = switch (result.outcome() == null ? "" : result.outcome()) {
			case "pull_request" -> runs.isPullRequest(result.pullRequest()) ? Status.PULL_REQUEST : Status.FAILED;
			case "questions" ->
				result.questions() == null || result.questions().isEmpty() ? Status.FAILED : Status.QUESTIONS;
			default -> Status.FAILED;
		};
		transaction.executeWithoutResult(transactionStatus -> save(one, result, status));
	}

	private void save(Active one, RunResult result, Status status) {
		boolean failed = status == Status.FAILED;
		// The key has changed if someone started it again in the meantime.
		List<UUID> addedBy = jdbc.sql("""
				UPDATE feature_request
				SET status = ?, title = coalesce(?, title), plan = coalesce(?, plan), pull_request = ?,
					failure = ?, failure_detail = ?
				WHERE run_key = ? AND status IN ('STARTING', 'RUNNING') RETURNING added_by
				""")
				.params(status.name(), clean(result.title()), clean(result.plan()),
						status == Status.PULL_REQUEST ? result.pullRequest() : null,
						failed ? result.reason() == null ? "other" : clean(result.reason()) : null,
						failed ? clean(result.detail()) : null, one.runKey())
				.query(UUID.class)
				.list();
		if (addedBy.isEmpty()) {
			return;
		}
		if (status == Status.QUESTIONS) {
			List<Question> questions = result.questions().stream()
					.limit(5)
					.map(question -> new Question(shorten(clean(question.question()), MAX_QUESTION_LENGTH),
							shorten(clean(question.assumption()), MAX_QUESTION_LENGTH)))
					.toList();
			jdbc.sql("""
					INSERT INTO feature_request_round (request_id, number, questions)
					SELECT ?, coalesce(max(number), 0) + 1, ?::jsonb FROM feature_request_round WHERE request_id = ?
					""").params(one.id(), json.writeValueAsString(questions), one.id()).update();
		}
		String message = switch (status) {
			case QUESTIONS -> "Claude has questions about your request";
			case PULL_REQUEST -> "Your request is ready to review";
			default -> "Your request could not be finished";
		};
		notifications.notify(addedBy.getFirst(),
				new Notification(message, shorten(one.request(), 100), one.id().toString(), "/requests"));
	}

	/** The database cannot store this character. */
	private static String clean(String text) {
		return text == null ? null : text.replace("\0", "");
	}

	private static String shorten(String text, int length) {
		int[] characters = text == null ? new int[0] : text.codePoints().limit(length + 1).toArray();
		return characters.length <= length ? new String(characters, 0, characters.length)
				: new String(characters, 0, length - 1) + "…";
	}

}
