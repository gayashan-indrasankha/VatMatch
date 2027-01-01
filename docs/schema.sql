-- VatMatch database: the whole result of the Flyway migrations. SchemaDocumentIT compares the two.
-- The rules that matter most are constraints here, so a bug in the Java code cannot break them.
-- Money is numeric(15,2), never floating point. Tested on PostgreSQL 18 (see plan/review.md).

CREATE TABLE app_user (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    username      text NOT NULL UNIQUE,
    password_hash text,                       -- empty only while the state is not ACTIVE
    display_name  text NOT NULL,
    role          text NOT NULL,
    auth_version  integer NOT NULL DEFAULT 0,   -- raised to end every session of the account
    email         text,                         -- empty for the accounts that the hash settings make
    state         text NOT NULL DEFAULT 'ACTIVE'
        CONSTRAINT app_user_state_check CHECK (state IN ('INVITED', 'ACTIVE', 'DISABLED')),
    demo          boolean NOT NULL DEFAULT false,  -- usable only in demo mode
    CONSTRAINT app_user_role_check CHECK (role IN ('PREPARER', 'APPROVER', 'ADMIN')),
    CONSTRAINT app_user_password_check CHECK (state <> 'ACTIVE' OR password_hash IS NOT NULL),
    UNIQUE (id, role)                       -- lets other tables insist on a role
);
-- One account for one address, whatever the case of its letters.
CREATE UNIQUE INDEX app_user_email_lower ON app_user (lower(email));

-- Always one row. Every import, approval and reset locks it first, so they take turns.
CREATE TABLE company (
    id          smallint PRIMARY KEY CHECK (id = 1),
    tin         text NOT NULL CHECK (tin ~ '^[0-9]{9}$'),
    name        text NOT NULL,
    current_run integer NOT NULL DEFAULT 0
);

CREATE TABLE supplier (
    tin  text PRIMARY KEY CHECK (tin ~ '^[0-9]{9}$'),
    name text NOT NULL                      -- from the latest upload. Only a label: the TIN decides
);

-- Ids below come from sequences in blocks of 50, so many rows can be saved in one batch.
CREATE SEQUENCE file_import_seq INCREMENT BY 50;
CREATE SEQUENCE import_problem_seq INCREMENT BY 50;
CREATE SEQUENCE purchase_seq INCREMENT BY 50;
CREATE SEQUENCE supplier_invoice_seq INCREMENT BY 50;
CREATE SEQUENCE credit_note_seq INCREMENT BY 50;
CREATE SEQUENCE record_change_seq INCREMENT BY 50;
CREATE SEQUENCE approval_seq INCREMENT BY 50;

-- The counts are worked out before anything is saved, so this row never needs an update.
CREATE TABLE file_import (
    id            bigint PRIMARY KEY,
    kind          text NOT NULL CHECK (kind IN ('PURCHASES', 'SUPPLIER_DOCUMENTS')),
    claim_month   date CHECK (extract(day FROM claim_month) = 1),   -- for purchases only
    file_name     text NOT NULL,            -- only displayed, never used as a path
    run_number    integer NOT NULL,         -- the run this import started, or the current one if it changed nothing
    added         integer NOT NULL,
    changed       integer NOT NULL,
    removed       integer NOT NULL,
    repeated      integer NOT NULL,
    rejected      integer NOT NULL,
    outside_month integer NOT NULL DEFAULT 0,   -- good rows dated in another month: was the right month chosen?
    imported_by   bigint NOT NULL,
    importer_role text NOT NULL DEFAULT 'PREPARER' CHECK (importer_role = 'PREPARER'),
    imported_at   timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (imported_by, importer_role) REFERENCES app_user (id, role),  -- only a preparer imports
    CHECK ((kind = 'PURCHASES') = (claim_month IS NOT NULL))
);

CREATE TABLE import_problem (
    id        bigint PRIMARY KEY,
    import_id bigint NOT NULL REFERENCES file_import,
    place     text NOT NULL,                -- "line 14", or the file's name inside the zip
    problem   text NOT NULL
);
CREATE INDEX import_problem_import ON import_problem (import_id);

CREATE TABLE purchase (
    id             bigint PRIMARY KEY,
    record_ref     text NOT NULL UNIQUE,    -- the company's own reference, such as a voucher number
    claim_month    date NOT NULL CHECK (extract(day FROM claim_month) = 1),
    supplier_tin   text NOT NULL REFERENCES supplier,
    invoice_number text NOT NULL,           -- as the company typed it
    invoice_date   date NOT NULL,
    net            numeric(15,2) NOT NULL CHECK (net > 0),
    vat            numeric(15,2) NOT NULL CHECK (vat > 0),
    import_id      bigint NOT NULL REFERENCES file_import   -- the last import that changed it
);
CREATE INDEX purchase_month ON purchase (claim_month);
CREATE INDEX purchase_supplier ON purchase (supplier_tin);

CREATE TABLE supplier_invoice (
    id           bigint PRIMARY KEY,
    supplier_tin text NOT NULL REFERENCES supplier,
    number       text NOT NULL,
    issue_date   date NOT NULL,
    net          numeric(15,2) NOT NULL CHECK (net > 0),
    vat          numeric(15,2) NOT NULL CHECK (vat > 0),
    import_id    bigint NOT NULL REFERENCES file_import,
    UNIQUE (supplier_tin, number)
);

CREATE TABLE credit_note (
    id             bigint PRIMARY KEY,
    supplier_tin   text NOT NULL REFERENCES supplier,
    number         text NOT NULL,
    invoice_number text NOT NULL,           -- the invoice it reduces, which may arrive later
    issue_date     date NOT NULL,
    net            numeric(15,2) NOT NULL CHECK (net > 0),
    vat            numeric(15,2) NOT NULL CHECK (vat > 0),
    import_id      bigint NOT NULL REFERENCES file_import,
    UNIQUE (supplier_tin, number)
);
CREATE INDEX credit_note_invoice ON credit_note (supplier_tin, invoice_number);

-- What is left to claim on each supplier invoice after its credit notes.
-- It can be zero or below, if the credit notes add up to more than the invoice.
CREATE VIEW invoice_balance AS
SELECT i.id AS invoice_id, i.supplier_tin, i.number, i.issue_date, i.net, i.vat,
       i.net - coalesce(c.net, 0) AS net_left,
       i.vat - coalesce(c.vat, 0) AS vat_left
FROM supplier_invoice i
LEFT JOIN (SELECT supplier_tin, invoice_number, sum(net) AS net, sum(vat) AS vat
           FROM credit_note
           GROUP BY supplier_tin, invoice_number) c
       ON c.supplier_tin = i.supplier_tin AND c.invoice_number = i.number;

-- One result for each purchase record.
CREATE TABLE match_result (
    purchase_id    bigint PRIMARY KEY REFERENCES purchase ON DELETE CASCADE,
    result         text NOT NULL,
    reason         text NOT NULL,
    differs        text CHECK (differs IN ('NET', 'VAT', 'BOTH')),
    invoice_id     bigint REFERENCES supplier_invoice,
    net_left       numeric(20,2),           -- the invoice's amounts when this result was decided. Wider than net,
    vat_left       numeric(20,2),           -- because many credit notes can take off more than the invoice had
    could_be       integer NOT NULL DEFAULT 0,  -- how many invoices an unclear record could be
    changed_in_run integer NOT NULL,        -- the last run that changed this result
    UNIQUE (purchase_id, invoice_id, result),   -- lets approval_item insist on a matched pair
    CHECK ((result, reason) IN (
        ('MATCHED', 'SAME_NUMBER'),
        ('MATCHED', 'SHORT_NUMBER'),
        ('MATCHED', 'MISTYPED_NUMBER'),
        ('AMOUNT_DIFFERS', 'AMOUNTS_DIFFER'),
        ('AMOUNT_DIFFERS', 'CREDIT_NOTE_NOT_DEDUCTED'),
        ('POSSIBLE_DUPLICATE', 'INVOICE_ALREADY_USED'),
        ('UNCLEAR', 'SEVERAL_INVOICES_FIT'),
        ('UNCLEAR', 'SEVERAL_RECORDS_FIT'),
        ('UNCLEAR', 'NUMBER_AND_AMOUNT_DISAGREE'),
        ('UNCLEAR', 'OTHER_SUPPLIER_FITS'),
        ('UNCLEAR', 'ONLY_AMOUNT_FITS'),
        ('NOT_REPORTED', 'NOTHING_FOUND'))),
    CHECK ((result = 'AMOUNT_DIFFERS') = (differs IS NOT NULL)),
    CHECK ((result IN ('UNCLEAR', 'NOT_REPORTED')) = (invoice_id IS NULL)),
    CHECK ((result = 'UNCLEAR') = (could_be > 0)),
    CHECK ((invoice_id IS NULL) = (net_left IS NULL) AND (invoice_id IS NULL) = (vat_left IS NULL)),
    CHECK (result <> 'MATCHED' OR (net_left > 0 AND vat_left > 0))   -- nothing left, nothing to claim
);
CREATE INDEX match_result_invoice ON match_result (invoice_id);
-- An invoice can be matched to only one purchase record.
CREATE UNIQUE INDEX one_match_per_invoice ON match_result (invoice_id) WHERE result = 'MATCHED';

-- For an unclear record: the invoices it could be, but only the first 20 by number.
-- One supplier with thousands of equal amounts would otherwise create millions of rows.
CREATE TABLE match_candidate (
    purchase_id bigint NOT NULL REFERENCES match_result ON DELETE CASCADE,
    invoice_id  bigint NOT NULL REFERENCES supplier_invoice,
    PRIMARY KEY (purchase_id, invoice_id)
);
CREATE INDEX match_candidate_invoice ON match_candidate (invoice_id);

-- Invoices with VAT left that no record has or could be (R7). Each run brings this list up to date.
CREATE TABLE unrecorded_invoice (
    invoice_id bigint PRIMARY KEY REFERENCES supplier_invoice
);

-- What changed on a record: one row for each import that changed its values, its result or what is left on
-- its invoice, or removed it.
-- before and after are both the whole record with its result (RecordVersion in api.yaml).
-- It keeps the reference and not a foreign key, so it outlives a record that is removed.
-- A record's first result needs no row: it is the "before" of its first change, or the current one.
CREATE TABLE record_change (
    id         bigint PRIMARY KEY,
    record_ref text NOT NULL,
    import_id  bigint NOT NULL REFERENCES file_import,
    kind       text NOT NULL CHECK (kind IN ('VALUES_CHANGED', 'RESULT_CHANGED', 'REMOVED')),
    before     jsonb NOT NULL,
    after      jsonb,
    CHECK ((kind = 'REMOVED') = (after IS NULL))
);
CREATE INDEX record_change_ref ON record_change (record_ref);
CREATE INDEX record_change_import ON record_change (import_id);

-- What the preparer decided about a mismatch. A note never changes a result.
CREATE TABLE review_note (
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    record_ref text NOT NULL,
    decision   text NOT NULL CHECK (decision IN ('ASKED_SUPPLIER', 'FIXING_OUR_BOOKS', 'NO_ACTION', 'OTHER')),
    note       text CHECK (length(note) BETWEEN 1 AND 500),
    on_run     integer NOT NULL,            -- shows if the result changed after the note was written
    written_by bigint NOT NULL REFERENCES app_user,
    written_at timestamptz NOT NULL DEFAULT now(),
    CHECK (decision <> 'OTHER' OR note IS NOT NULL)
);
CREATE INDEX review_note_ref ON review_note (record_ref);

CREATE TABLE approval (
    id            bigint PRIMARY KEY,
    request_key   uuid NOT NULL UNIQUE,     -- sent by the browser, so a repeated click is recognised
    request_hash  text NOT NULL,            -- shows whether the repeated request asks for the same thing
    viewed_run    integer NOT NULL,
    approved_by   bigint NOT NULL,
    approver_role text NOT NULL DEFAULT 'APPROVER' CHECK (approver_role = 'APPROVER'),
    approved_at   timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (approved_by, approver_role) REFERENCES app_user (id, role)   -- only an approver approves
);

CREATE TABLE approval_item (
    purchase_id bigint PRIMARY KEY REFERENCES purchase,              -- a record is approved only once
    invoice_id  bigint NOT NULL UNIQUE REFERENCES supplier_invoice,  -- an invoice is claimed only once
    result      text NOT NULL DEFAULT 'MATCHED' CHECK (result = 'MATCHED'),
    approval_id bigint NOT NULL REFERENCES approval,
    net         numeric(15,2) NOT NULL,     -- the invoice's amounts at the moment of approval
    vat         numeric(15,2) NOT NULL,
    FOREIGN KEY (purchase_id, invoice_id, result)                    -- only a matched pair can be approved,
        REFERENCES match_result (purchase_id, invoice_id, result)    -- and it stays matched afterwards
);
CREATE INDEX approval_item_approval ON approval_item (approval_id);

CREATE TABLE audit_event (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    happened_at timestamptz NOT NULL DEFAULT now(),
    actor       text NOT NULL,              -- the username, kept as text so the line reads on its own
    action      text NOT NULL CHECK (action IN ('PURCHASES_IMPORTED', 'DOCUMENTS_IMPORTED', 'IMPORT_REFUSED',
                                                'NOTE_WRITTEN', 'APPROVED', 'APPROVAL_REFUSED', 'DEMO_RESET')),
    details     jsonb NOT NULL
);

-- These can be added to, but not changed or deleted row by row.
-- Only the demo reset empties them, with TRUNCATE.
CREATE FUNCTION refuse_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'rows in % cannot be changed or deleted', TG_TABLE_NAME;
END $$;
CREATE TRIGGER file_import_is_final BEFORE UPDATE OR DELETE ON file_import
    FOR EACH ROW EXECUTE FUNCTION refuse_change();
CREATE TRIGGER import_problem_is_final BEFORE UPDATE OR DELETE ON import_problem
    FOR EACH ROW EXECUTE FUNCTION refuse_change();
CREATE TRIGGER supplier_invoice_is_final BEFORE UPDATE OR DELETE ON supplier_invoice
    FOR EACH ROW EXECUTE FUNCTION refuse_change();
CREATE TRIGGER credit_note_is_final BEFORE UPDATE OR DELETE ON credit_note
    FOR EACH ROW EXECUTE FUNCTION refuse_change();
CREATE TRIGGER record_change_is_final BEFORE UPDATE OR DELETE ON record_change
    FOR EACH ROW EXECUTE FUNCTION refuse_change();
CREATE TRIGGER review_note_is_final BEFORE UPDATE OR DELETE ON review_note
    FOR EACH ROW EXECUTE FUNCTION refuse_change();
CREATE TRIGGER approval_is_final BEFORE UPDATE OR DELETE ON approval
    FOR EACH ROW EXECUTE FUNCTION refuse_change();
CREATE TRIGGER approval_item_is_final BEFORE UPDATE OR DELETE ON approval_item
    FOR EACH ROW EXECUTE FUNCTION refuse_change();
CREATE TRIGGER audit_event_is_final BEFORE UPDATE OR DELETE ON audit_event
    FOR EACH ROW EXECUTE FUNCTION refuse_change();

-- An approved purchase record keeps its values. (The foreign keys already stop it being removed.)
CREATE FUNCTION refuse_change_after_approval() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (SELECT 1 FROM approval_item WHERE purchase_id = OLD.id) THEN
        RAISE EXCEPTION 'purchase record % is approved and cannot be changed', OLD.record_ref;
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER approved_purchase_is_final BEFORE UPDATE ON purchase
    FOR EACH ROW EXECUTE FUNCTION refuse_change_after_approval();

-- Sessions, as Spring Session delivers them for PostgreSQL. A session holds only the id of the
-- account and its auth_version. The demo reset does not empty these two tables.
CREATE TABLE spring_session (
    primary_id            char(36) NOT NULL,
    session_id            char(36) NOT NULL,
    creation_time         bigint NOT NULL,
    last_access_time      bigint NOT NULL,
    max_inactive_interval integer NOT NULL,
    expiry_time           bigint NOT NULL,
    principal_name        varchar(100),
    CONSTRAINT spring_session_pk PRIMARY KEY (primary_id)
);
CREATE UNIQUE INDEX spring_session_ix1 ON spring_session (session_id);
CREATE INDEX spring_session_ix2 ON spring_session (expiry_time);
CREATE INDEX spring_session_ix3 ON spring_session (principal_name);

CREATE TABLE spring_session_attributes (
    session_primary_id char(36) NOT NULL,
    attribute_name     varchar(200) NOT NULL,
    attribute_bytes    bytea NOT NULL,
    CONSTRAINT spring_session_attributes_pk PRIMARY KEY (session_primary_id, attribute_name),
    CONSTRAINT spring_session_attributes_fk FOREIGN KEY (session_primary_id)
        REFERENCES spring_session (primary_id) ON DELETE CASCADE
);

-- Who signed in, or tried to, and when (R27). It is not part of the history: a reset of the demo
-- keeps it. The application deletes the rows that are too old or too many, and nothing else does.
CREATE TABLE access_event (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    occurred_at     timestamptz NOT NULL,
    kind            text NOT NULL
        CONSTRAINT access_event_kind_check CHECK (kind IN ('SIGNED_IN', 'SIGN_IN_FAILED', 'SIGNED_OUT')),
    user_id         bigint REFERENCES app_user,  -- empty when no account was meant
    by_user_id      bigint REFERENCES app_user,  -- the administrator who did it to that account
    network_address text                         -- empty (NULL) for a demo account
);
CREATE INDEX access_event_time ON access_event (occurred_at);

CREATE TRIGGER access_event_is_unchanged BEFORE UPDATE ON access_event
    FOR EACH ROW EXECUTE FUNCTION refuse_change();
CREATE TRIGGER access_event_is_not_emptied BEFORE TRUNCATE ON access_event
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_change();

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
