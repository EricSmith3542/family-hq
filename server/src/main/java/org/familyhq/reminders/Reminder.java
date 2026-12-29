package org.familyhq.reminders;

import java.time.Instant;
import java.util.UUID;

record Reminder(UUID id, String title, Instant dueAt) {
}
