-- The reason an admin gives, in their own words, for freezing or unfreezing an account.
ALTER TABLE audit_log
    ADD COLUMN note TEXT CONSTRAINT audit_log_note_length CHECK (char_length(note) <= 140);
