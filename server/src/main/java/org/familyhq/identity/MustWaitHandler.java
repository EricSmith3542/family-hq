package org.familyhq.identity;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** The reply to any request that checks a password, after too many wrong ones. */
@RestControllerAdvice
class MustWaitHandler {

	@ExceptionHandler
	ResponseEntity<Void> mustWait(Accounts.MustWait ex) {
		return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
				.header(HttpHeaders.RETRY_AFTER, Long.toString(ex.timeLeft().toSeconds()))
				.build();
	}

}
