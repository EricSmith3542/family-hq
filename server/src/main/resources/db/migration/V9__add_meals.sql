-- Food in the house, recipes, and how often Claude was asked about them. See decision 0008.
CREATE TABLE pantry_item (
    id         uuid        PRIMARY KEY,
    name       text        NOT NULL CHECK (length(name) BETWEEN 1 AND 100),
    -- Free text, such as "2 tins". Empty if not given.
    quantity   text        CHECK (length(quantity) BETWEEN 1 AND 50),
    -- The only person who can see it, or empty when shared.
    private_to uuid        REFERENCES household_member,
    added_by   uuid        NOT NULL REFERENCES household_member,
    added_at   timestamptz NOT NULL DEFAULT now(),
    version    integer     NOT NULL DEFAULT 1,
    -- Used up ones are no longer shown, but are kept.
    removed_at timestamptz,
    removed_by uuid        REFERENCES household_member
);

CREATE TABLE recipe (
    id          uuid        PRIMARY KEY,
    title       text        NOT NULL CHECK (length(title) BETWEEN 1 AND 100),
    -- A list of names, each with an optional quantity.
    ingredients jsonb       NOT NULL CHECK (length(ingredients::text) <= 20000),
    steps       text        NOT NULL CHECK (length(steps) <= 10000),
    private_to  uuid        REFERENCES household_member,
    added_by    uuid        NOT NULL REFERENCES household_member,
    created_at  timestamptz NOT NULL DEFAULT now(),
    version     integer     NOT NULL DEFAULT 1,
    deleted_at  timestamptz,
    deleted_by  uuid        REFERENCES household_member
);

-- Each time someone's request went to Claude, to limit the cost in a day.
CREATE TABLE ai_use (
    member_id uuid        NOT NULL REFERENCES household_member,
    used_at   timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX ON ai_use (member_id, used_at);
