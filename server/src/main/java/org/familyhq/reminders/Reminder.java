package org.familyhq.reminders;

import java.time.Instant;
import java.util.UUID;

/** @param addedBy the name of the person who added it */
record Reminder(UUID id, String title, Instant dueAt, boolean isPrivate, String addedBy) {
}
