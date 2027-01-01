package org.familyhq.requests;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.familyhq.identity.SignedIn;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/requests")
class FeatureRequestController {

	private static final int MAX_LENGTH = 4000;

	private final FeatureRequests requests;

	private final GitHubRuns runs;

	FeatureRequestController(FeatureRequests requests, GitHubRuns runs) {
		this.requests = requests;
		this.runs = runs;
	}

	/** @param isSetUp whether there is a token for GitHub. Without one, nothing can be sent */
	record Overview(boolean isSetUp, List<FeatureRequest> requests) {
	}

	record NewRequest(@NotNull UUID id,
			@NotBlank @Size(max = MAX_LENGTH) @Pattern(regexp = "[^\\x00]*") String request, boolean skipQuestions) {
	}

	/** @param round the questions that the person was looking at */
	record Answer(@NotNull Integer round, @Size(max = MAX_LENGTH) @Pattern(regexp = "[^\\x00]*") String answer,
			boolean startNow) {

		@AssertTrue
		boolean isAnsweredOrStarted() {
			return startNow || (answer != null && !answer.isBlank());
		}

	}

	@GetMapping
	Overview overview() {
		return new Overview(runs.isSetUp(), requests.all());
	}

	@PostMapping
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void add(@Valid @RequestBody NewRequest request, @AuthenticationPrincipal Jwt token) {
		requests.add(SignedIn.from(token).memberId(), request.id(), request.request().strip(),
				request.skipQuestions());
	}

	@PostMapping("/{id}/answer")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void answer(@PathVariable UUID id, @Valid @RequestBody Answer request, @AuthenticationPrincipal Jwt token) {
		String answer = request.answer() == null || request.answer().isBlank() ? null : request.answer().strip();
		requests.answer(SignedIn.from(token).memberId(), id, request.round(), answer, request.startNow());
	}

	@PostMapping("/{id}/retry")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void retry(@PathVariable UUID id, @AuthenticationPrincipal Jwt token) {
		requests.retry(SignedIn.from(token).memberId(), id);
	}

}
