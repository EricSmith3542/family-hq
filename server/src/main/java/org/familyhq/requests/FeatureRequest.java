package org.familyhq.requests;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Something a person asked the bot to add to the app.
 *
 * @param addedBy the name of the person who asked
 * @param title the bot's own, or null before it has planned anything
 * @param runUrl where to follow the latest run, or null before it starts
 * @param failure why the latest run stopped, such as {@code limit}. See the bot's README
 */
record FeatureRequest(UUID id, String request, String addedBy, Instant createdAt, Status status, String title,
		String plan, String pullRequest, String runUrl, String failure, String failureDetail, List<Round> rounds) {

	enum Status {
		/** GitHub has not been told yet, or has not confirmed it. */
		STARTING,
		RUNNING,
		/** Waiting for a person. */
		QUESTIONS,
		PULL_REQUEST,
		FAILED
	}

	/** @param answer null until someone answers, or if they started without answering */
	record Round(int number, List<Question> questions, String answer) {
	}

	/** @param assumption what the bot does without an answer */
	record Question(String question, String assumption) {
	}

}
