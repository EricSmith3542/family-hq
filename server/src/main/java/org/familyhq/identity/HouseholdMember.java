package org.familyhq.identity;

import java.util.UUID;

import org.springframework.data.annotation.Id;

public record HouseholdMember(@Id UUID id, String name) {
}
