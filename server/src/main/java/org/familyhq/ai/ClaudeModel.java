package org.familyhq.ai;

import java.time.Duration;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicInvalidDataException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.PermissionDeniedException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.errors.UnauthorizedException;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.MessageCreateParams;

import org.familyhq.ai.AiUnavailableException.Reason;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Claude, through Anthropic's API and billed by use. */
@Component
class ClaudeModel implements AiModel {

	private static final Logger log = LoggerFactory.getLogger(ClaudeModel.class);

	private static final long MAX_ANSWER_TOKENS = 16_000;

	private static final int PAYMENT_REQUIRED = 402;

	private final String model;

	/** Null when there is no key. */
	private final AnthropicClient client;

	ClaudeModel(@Value("${family-hq.ai.api-key}") String apiKey, @Value("${family-hq.ai.model}") String model,
			@Value("${family-hq.ai.base-url}") String baseUrl) {
		this.model = model;
		this.client = apiKey.isBlank() ? null
				: AnthropicOkHttpClient.builder().apiKey(apiKey).baseUrl(baseUrl).timeout(Duration.ofMinutes(5)).build();
	}

	@Override
	public boolean isSetUp() {
		return client != null;
	}

	@Override
	public <T> T read(String instructions, String text, Class<T> shape) {
		if (client == null) {
			throw new AiUnavailableException(Reason.NOT_SET_UP, null);
		}
		try {
			var response = client.beta().messages().create(MessageCreateParams.builder()
					.model(model)
					.maxTokens(MAX_ANSWER_TOKENS)
					.system(instructions)
					.addUserMessage(text)
					// If a safety check wrongly refuses an email, another Claude model tries it.
					.fallbacksDefault()
					.addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
					.outputConfig(shape, BetaOutputConfig.Effort.MEDIUM)
					.build());
			BetaStopReason stop = response.stopReason().orElse(null);
			if (!BetaStopReason.END_TURN.equals(stop)) {
				throw new AiAnswerException("Stopped early: " + stop);
			}
			return response.content().stream()
					.flatMap(block -> block.text().stream())
					.reduce((earlier, last) -> last)
					.orElseThrow(() -> new AiAnswerException("Empty answer"))
					.text();
		}
		catch (UnauthorizedException | PermissionDeniedException ex) {
			throw new AiUnavailableException(Reason.KEY_REJECTED, ex);
		}
		catch (RateLimitException ex) {
			throw new AiUnavailableException(Reason.LIMIT_REACHED, ex);
		}
		catch (AnthropicServiceException ex) {
			// Says what was wrong with the request, such as an unknown model. No email text.
			log.warn("The AI service answered {}", ex.statusCode());
			throw new AiUnavailableException(
					ex.statusCode() == PAYMENT_REQUIRED ? Reason.LIMIT_REACHED : Reason.UNREACHABLE, ex);
		}
		catch (AnthropicInvalidDataException ex) {
			// The cause is left out, because it can quote the answer.
			throw new AiAnswerException("Not in the expected shape");
		}
		catch (AnthropicException ex) {
			throw new AiUnavailableException(Reason.UNREACHABLE, ex);
		}
	}

}
