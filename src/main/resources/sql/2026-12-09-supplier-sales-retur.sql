-- Sales contacts under a supplier, plus the retur (return to supplier) document.
-- Apply manually (no Flyway). No foreign keys: the migrated dump has no primary keys on supplier/client either. Retur stock rows use the new kartu stok type RETUR
-- (ordinal 9, appended at the end of TipeKartuStok).

CREATE SEQUENCE IF NOT EXISTS supplier_sales_sequences START WITH 1 INCREMENT BY 1;

CREATE TABLE IF NOT EXISTS supplier_sales (
    sales_id     BIGINT PRIMARY KEY,
    supplier_id  BIGINT NOT NULL,
    client_id    BIGINT,
    sales_name   VARCHAR(255) NOT NULL,
    sales_phone  VARCHAR(50),
    created_at   TIMESTAMP,
    updated_at   TIMESTAMP,
    deleted_at   TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_supplier_sales_supplier ON supplier_sales (supplier_id);

CREATE SEQUENCE IF NOT EXISTS retur_sequences START WITH 1 INCREMENT BY 1;
CREATE SEQUENCE IF NOT EXISTS retur_detail_sequences START WITH 1 INCREMENT BY 1;

CREATE TABLE IF NOT EXISTS retur (
    retur_id      BIGINT PRIMARY KEY,
    retur_number  VARCHAR(20) NOT NULL,
    client_id     BIGINT,
    supplier_id   BIGINT,
    sales_id      BIGINT,
    status_retur  VARCHAR(20) NOT NULL DEFAULT 'DISERAHKAN',
    created_by    BIGINT,
    updated_by    BIGINT,
    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    deleted_at    TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_retur_client_created ON retur (client_id, created_at);

CREATE TABLE IF NOT EXISTS retur_detail (
    retur_detail_id  BIGINT PRIMARY KEY,
    retur_id         BIGINT NOT NULL,
    product_id       BIGINT,
    short_name       VARCHAR(255),
    full_name        VARCHAR(255),
    qty              BIGINT NOT NULL,
    reason           VARCHAR(500),
    created_at       TIMESTAMP,
    updated_at       TIMESTAMP,
    deleted_at       TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_retur_detail_retur ON retur_detail (retur_id);

-- Own daily counter for the RT number (kasir, inden and preorder share another one).
CREATE TABLE IF NOT EXISTS retur_counter (
    counter_date  DATE PRIMARY KEY,
    last_counter  BIGINT NOT NULL
);
