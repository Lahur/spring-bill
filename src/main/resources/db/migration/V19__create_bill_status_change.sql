-- Short-lived log of bill status changes; rows are purged by BillStatusChangeCleanupScheduler.
-- No foreign key to bill: bills are periodically deleted and re-synced, which must not touch the log.
CREATE TABLE bill_status_change (
    id           UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id    UUID         NOT NULL,
    system_id    BIGINT       NOT NULL,
    bill_type    VARCHAR(50)  NOT NULL,
    full_bill_id VARCHAR(255) NOT NULL,
    old_status   VARCHAR(50),
    new_status   VARCHAR(50),
    changed_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_bill_status_change_tenant_changed_at ON bill_status_change (tenant_id, changed_at);

-- Recorded by a trigger so that every code path updating a bill is covered.
CREATE FUNCTION record_bill_status_change() RETURNS trigger AS $$
BEGIN
    INSERT INTO bill_status_change (tenant_id, system_id, bill_type, full_bill_id, old_status, new_status)
    VALUES (NEW.tenant_id, NEW.system_id, NEW.bill_type, NEW.full_bill_id, OLD.document_status, NEW.document_status);
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

-- Updates only: the initial insert of a bill is not a status change.
CREATE TRIGGER trg_bill_status_change
    AFTER UPDATE ON bill
    FOR EACH ROW
    WHEN (OLD.document_status IS DISTINCT FROM NEW.document_status)
    EXECUTE FUNCTION record_bill_status_change();
