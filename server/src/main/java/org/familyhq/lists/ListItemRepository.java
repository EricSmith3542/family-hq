package org.familyhq.lists;

import java.util.UUID;

import org.springframework.data.repository.ListCrudRepository;

interface ListItemRepository extends ListCrudRepository<ListItem, UUID> {
}
