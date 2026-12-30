-- Bills that haven't been issued yet.
CREATE TABLE bill_draft (
    id                 UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id          UUID         NOT NULL,
    bill_type          VARCHAR(50)  NOT NULL,
    full_bill_id       VARCHAR(255) NOT NULL,
    client_oib         VARCHAR(11)  NOT NULL,
    client_name        VARCHAR(255) NOT NULL,
    client_address     VARCHAR(255) NOT NULL,
    client_city        VARCHAR(255) NOT NULL,
    client_postal_code VARCHAR(20)  NOT NULL,
    order_number       VARCHAR(255),
    vat_category       VARCHAR(50)  NOT NULL,
    bill_date          DATE         NOT NULL,
    bill_time          TIME         NOT NULL,
    due_date           DATE         NOT NULL
);

CREATE INDEX idx_bill_draft_tenant_id ON bill_draft (tenant_id);

CREATE TABLE bill_draft_item (
    id            UUID           PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     UUID           NOT NULL,
    bill_draft_id UUID           NOT NULL REFERENCES bill_draft (id) ON DELETE CASCADE,
    item_order    INT            NOT NULL,
    name          VARCHAR(255)   NOT NULL,
    description   VARCHAR(500)   NOT NULL,
    base_amount   NUMERIC(19, 2) NOT NULL
);

CREATE INDEX idx_bill_draft_item_tenant_id ON bill_draft_item (tenant_id);
CREATE INDEX idx_bill_draft_item_bill_draft_id ON bill_draft_item (bill_draft_id);
