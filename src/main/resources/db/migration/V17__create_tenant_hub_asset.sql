-- Tenant templates/images for hub-bill PDF rendering, moved out of hub-bill's own database. The
-- files live in Cloudflare R2; this only keeps their object keys. Replaces tenant_api_key.hub_tenant_id,
-- which named the tenant in hub-bill's database.
CREATE TABLE tenant_hub_asset (
    id         UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id  UUID         NOT NULL REFERENCES tenant (id) ON DELETE CASCADE,
    asset_type VARCHAR(64)  NOT NULL,
    path       VARCHAR(512) NOT NULL,
    UNIQUE (tenant_id, asset_type)
);

ALTER TABLE tenant_api_key DROP COLUMN hub_tenant_id;
