package org.familyhq.requests;

import java.util.List;

/**
 * How a run went. Matches result.json in .github/workflows/feature-request.yml.
 *
 * @param outcome {@code pull_request}, {@code questions} or {@code failed}
 */
record RunResult(String outcome, String title, String plan, String pullRequest,
		List<FeatureRequest.Question> questions, String reason, String detail) {

	static RunResult failed(String reason) {
		return new RunResult("failed", null, null, null, null, reason, null);
	}

}
