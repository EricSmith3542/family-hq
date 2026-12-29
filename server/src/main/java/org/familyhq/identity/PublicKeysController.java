package org.familyhq.identity;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** PowerSync reads this to check tokens. */
@RestController
class PublicKeysController {

	private final Tokens tokens;

	PublicKeysController(Tokens tokens) {
		this.tokens = tokens;
	}

	@GetMapping("/internal/public-keys")
	Map<String, Object> publicKeys() {
		return tokens.publicKeys().toJSONObject();
	}

}
