-- Accounts get an email address, a state and the role of an administrator.
--
-- Version 1.0.0 must still run on this database (docs/design.md "Going back to 1.0.0"): a new column
-- of an old table may be empty or has a default, no new table points at a table that the reset
-- empties, and 1.0.0 reads only its own accounts, which keep the values that it knows.

ALTER TABLE app_user ADD COLUMN email text;
ALTER TABLE app_user ADD COLUMN state text NOT NULL DEFAULT 'ACTIVE'
    CONSTRAINT app_user_state_check CHECK (state IN ('INVITED', 'ACTIVE', 'DISABLED'));
-- A demo account has a public password and can be used only in demo mode.
ALTER TABLE app_user ADD COLUMN demo boolean NOT NULL DEFAULT false;

-- An invited person has no password yet.
ALTER TABLE app_user ALTER COLUMN password_hash DROP NOT NULL;
ALTER TABLE app_user ADD CONSTRAINT app_user_password_check
    CHECK (state <> 'ACTIVE' OR password_hash IS NOT NULL);

ALTER TABLE app_user DROP CONSTRAINT app_user_role_check;
ALTER TABLE app_user ADD CONSTRAINT app_user_role_check
    CHECK (role IN ('PREPARER', 'APPROVER', 'ADMIN'));

-- One account for one address, whatever the case of its letters.
CREATE UNIQUE INDEX app_user_email_lower ON app_user (lower(email));
