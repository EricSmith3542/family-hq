-- What people ask the bot to add to the app. See decision 0007.
CREATE TABLE feature_request (
    id             uuid        PRIMARY KEY,
    request        text        NOT NULL CHECK (length(request) BETWEEN 1 AND 4000),
    -- Build it without asking anything.
    skip_questions boolean     NOT NULL,
    status         text        NOT NULL DEFAULT 'STARTING'
        CHECK (status IN ('STARTING', 'RUNNING', 'QUESTIONS', 'PULL_REQUEST', 'FAILED')),
    added_by       uuid        NOT NULL REFERENCES household_member,
    created_at     timestamptz NOT NULL DEFAULT now(),
    -- The latest run. Every run has a new key, which is part of its name on GitHub. That is
    -- how to find one that started although GitHub's answer was lost.
    run_key        uuid        NOT NULL DEFAULT gen_random_uuid(),
    start_attempts integer     NOT NULL DEFAULT 0,
    run_id         bigint,
    -- What the bot wrote.
    title          text,
    plan           text,
    pull_request   text,
    failure        text,
    failure_detail text
);

CREATE INDEX ON feature_request (created_at) WHERE status IN ('STARTING', 'RUNNING');

-- Each time the bot asked something. The answer is empty until someone gives one, and stays
-- empty if they chose to start without answering.
CREATE TABLE feature_request_round (
    request_id uuid    NOT NULL REFERENCES feature_request ON DELETE CASCADE,
    number     integer NOT NULL,
    -- A list of questions, each with what the bot assumes without an answer.
    questions  jsonb   NOT NULL,
    answer     text,
    PRIMARY KEY (request_id, number)
);

-- Who started a run and when, to limit how many can start in a day.
CREATE TABLE feature_request_start (
    member_id  uuid        NOT NULL REFERENCES household_member,
    started_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX ON feature_request_start (started_at);
