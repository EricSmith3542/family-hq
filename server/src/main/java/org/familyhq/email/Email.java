package org.familyhq.email;

import java.time.Instant;

/**
 * One email, with its body as plain text. Anyone can send an email saying anything, so
 * nothing in it can be trusted.
 *
 * @param sender the address it says it came from, in lower case
 */
public record Email(String id, String sender, String subject, Instant receivedAt, String text) {
}
