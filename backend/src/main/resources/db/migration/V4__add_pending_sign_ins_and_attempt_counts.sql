-- The second step of a sign-in, and the counters of its limits (R23, R26).
--
-- Version 1.0.0 must still run on this database (docs/design.md "Going back to 1.0.0"): both tables
-- are new, neither points at a table that the reset empties, and 1.0.0 reads neither of them.

-- A password was right and the code is not typed yet. Only hashes are kept: of the cookie value,
-- and of the cookie value together with the code.
CREATE TABLE pending_sign_in (
    token_hash   bytea PRIMARY KEY CHECK (octet_length(token_hash) = 32),
    user_id      bigint NOT NULL REFERENCES app_user,
    auth_version integer NOT NULL,  -- the version that the password step saw
    code_hash    bytea NOT NULL CHECK (octet_length(code_hash) = 32),
    tries        integer NOT NULL DEFAULT 0 CONSTRAINT pending_sign_in_tries_check CHECK (tries BETWEEN 0 AND 5),
    codes_sent   integer NOT NULL DEFAULT 1 CONSTRAINT pending_sign_in_codes_check CHECK (codes_sent BETWEEN 1 AND 4),
    last_sent_at timestamptz NOT NULL,
    expires_at   timestamptz NOT NULL
);
CREATE INDEX pending_sign_in_expiry ON pending_sign_in (expires_at);

-- One counter for each limit, subject and window of time. The subject is an address, a network or
-- an account, and only its hash is kept.
CREATE TABLE attempt_count (
    kind         text NOT NULL
        CONSTRAINT attempt_count_kind_check CHECK (kind IN ('SIGN_IN_STARTED', 'WRONG_PASSWORD_FOR_ADDRESS',
            'WRONG_PASSWORD_FROM_NETWORK', 'WRONG_CODE', 'CODE_SENT')),
    subject_hash bytea NOT NULL CHECK (octet_length(subject_hash) = 32),
    window_start timestamptz NOT NULL,
    attempts     integer NOT NULL CONSTRAINT attempt_count_attempts_check CHECK (attempts >= 0),
    PRIMARY KEY (kind, subject_hash, window_start)
);
