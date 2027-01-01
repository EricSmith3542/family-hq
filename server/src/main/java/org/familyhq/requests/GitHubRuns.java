package org.familyhq.requests;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Starts the bot on GitHub and collects its results. The bot itself is in
 * .github/feature-bot. An {@link IOException} means that trying again later may work.
 */
@Component
class GitHubRuns {

	private static final String WORKFLOW = "/actions/workflows/feature-request.yml";

	private static final Duration TIMEOUT = Duration.ofSeconds(10);

	/** Far more than a result needs. */
	private static final int MAX_BYTES = 2_000_000;

	private final String address;

	private final String repository;

	private final String token;

	private final ObjectMapper json;

	private final HttpClient http = HttpClient.newBuilder()
			.connectTimeout(TIMEOUT)
			.followRedirects(HttpClient.Redirect.NEVER)
			.build();

	GitHubRuns(@Value("${family-hq.requests.github}") String address,
			@Value("${family-hq.requests.repository}") String repository,
			@Value("${family-hq.requests.token}") String token, ObjectMapper json) {
		this.address = address;
		this.repository = repository;
		this.token = token.strip();
		this.json = json;
	}

	/** GitHub will keep saying no until someone changes the settings. */
	static class Refused extends Exception {

		Refused(int status) {
			super("GitHub answered " + status);
		}

	}

	boolean isSetUp() {
		return !token.isEmpty();
	}

	String urlOf(long runId) {
		return "https://github.com/" + repository + "/actions/runs/" + runId;
	}

	boolean isPullRequest(String url) {
		return url != null && url.matches("https://github\\.com/\\Q" + repository + "\\E/pull/\\d+");
	}

	/** Returns the run's number, or nothing if GitHub started it without saying which it is. */
	OptionalLong start(UUID key, String conversation, boolean skipQuestions) throws IOException, Refused {
		// GitHub wants every input as text, except for true and false.
		String body = json.writeValueAsString(Map.of("ref", "main", "inputs", Map.of("request_id", key.toString(),
				"conversation", conversation, "skip_questions", skipQuestions)));
		HttpResponse<byte[]> answer = send(request(WORKFLOW + "/dispatches")
				.POST(HttpRequest.BodyPublishers.ofString(body)).build());
		requireSuccess(answer);
		long id = answer.body().length == 0 ? 0 : read(answer).path("workflow_run_id").asLong(0);
		return id == 0 ? OptionalLong.empty() : OptionalLong.of(id);
	}

	/** Finds a recently started run by its key. */
	OptionalLong find(UUID key) throws IOException, Refused {
		HttpResponse<byte[]> answer = send(request(WORKFLOW + "/runs?per_page=50").build());
		requireSuccess(answer);
		for (JsonNode run : read(answer).path("workflow_runs")) {
			// See run-name in feature-request.yml.
			if (run.path("display_title").asString("").equals("Feature request " + key)) {
				return OptionalLong.of(run.path("id").asLong());
			}
		}
		return OptionalLong.empty();
	}

	/** Returns nothing while the run is still going. */
	Optional<RunResult> result(long runId) throws IOException, Refused {
		HttpResponse<byte[]> run = send(request("/actions/runs/" + runId).build());
		if (run.statusCode() == 404) {
			return Optional.of(RunResult.failed("other")); // Someone deleted it.
		}
		requireSuccess(run);
		if (!read(run).path("status").asString("").equals("completed")) {
			return Optional.empty();
		}
		HttpResponse<byte[]> files = send(request("/actions/runs/" + runId + "/artifacts?name=result").build());
		requireSuccess(files);
		JsonNode file = read(files).path("artifacts").path(0);
		if (file.isMissingNode()) {
			return Optional.of(RunResult.failed("other")); // Such as when it was cancelled.
		}
		if (file.path("expired").asBoolean(false)) {
			return Optional.of(RunResult.failed("expired"));
		}
		return Optional.of(download(file.path("id").asLong()));
	}

	private RunResult download(long fileId) throws IOException, Refused {
		HttpResponse<byte[]> answer = send(request("/actions/artifacts/" + fileId + "/zip").build());
		String location = answer.headers().firstValue("Location").orElse(null);
		if (location != null) {
			// The file is kept by another company, which must not receive the token.
			answer = send(HttpRequest.newBuilder(URI.create(location)).timeout(TIMEOUT).build());
		}
		requireSuccess(answer);
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(answer.body()))) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
				if (entry.getName().equals("result.json")) {
					RunResult result = json.readValue(zip.readNBytes(MAX_BYTES), RunResult.class);
					return result == null ? RunResult.failed("other") : result;
				}
			}
		}
		catch (JacksonException ex) {
			return RunResult.failed("other");
		}
		return RunResult.failed("other");
	}

	private HttpRequest.Builder request(String path) {
		return HttpRequest.newBuilder(URI.create(address + "/repos/" + repository + path))
				.timeout(TIMEOUT)
				.header("Accept", "application/vnd.github+json")
				.header("Authorization", "Bearer " + token)
				.header("X-GitHub-Api-Version", "2026-03-10");
	}

	private HttpResponse<byte[]> send(HttpRequest request) throws IOException {
		try {
			return http.send(request, info -> HttpResponse.BodySubscribers.limiting(
					HttpResponse.BodySubscribers.ofByteArray(), MAX_BYTES));
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IOException("stopped while waiting for GitHub");
		}
	}

	private static void requireSuccess(HttpResponse<?> answer) throws IOException, Refused {
		int status = answer.statusCode();
		if (status >= 200 && status < 300) {
			return;
		}
		boolean tooMany = status == 429 || answer.headers().firstValue("Retry-After").isPresent()
				|| answer.headers().firstValue("X-RateLimit-Remaining").orElse("").equals("0");
		if (status >= 500 || tooMany) {
			throw new IOException("GitHub answered " + status);
		}
		throw new Refused(status);
	}

	private JsonNode read(HttpResponse<byte[]> answer) throws IOException {
		try {
			return json.readTree(answer.body());
		}
		catch (JacksonException ex) {
			throw new IOException("GitHub's answer could not be read");
		}
	}

}
