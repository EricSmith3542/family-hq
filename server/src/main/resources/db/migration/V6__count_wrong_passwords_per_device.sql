-- Wrong passwords when signing out another device, counted for the device they were
-- typed on. Those on the sign-in page are still counted in the password table.
ALTER TABLE device
    ADD COLUMN failed_attempts integer NOT NULL DEFAULT 0,
    ADD COLUMN locked_until    timestamptz;
