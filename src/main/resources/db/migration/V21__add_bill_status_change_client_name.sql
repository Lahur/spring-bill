-- Changes recorded before this migration get the default.
ALTER TABLE bill_status_change ADD COLUMN client_name VARCHAR(255) NOT NULL DEFAULT 'N/A';

CREATE OR REPLACE FUNCTION record_bill_status_change() RETURNS trigger AS $$
BEGIN
    INSERT INTO bill_status_change (tenant_id, system_id, bill_type, full_bill_id, client_name, old_status, new_status)
    VALUES (NEW.tenant_id, NEW.system_id, NEW.bill_type, NEW.full_bill_id, NEW.client_name, OLD.document_status, NEW.document_status);
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;
