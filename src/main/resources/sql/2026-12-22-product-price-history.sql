-- Append-only price history, so deleting or editing a pembelian can restore the previous price.
-- product and product_prices keep holding the active price. Apply manually (no Flyway); safe to re-run.
-- Stop the old app before running: a price it changes after the backfill would be missing from history.

CREATE SEQUENCE IF NOT EXISTS product_price_history_sequences START WITH 1 INCREMENT BY 1;

CREATE TABLE IF NOT EXISTS product_price_history (
    history_id      BIGINT PRIMARY KEY,
    product_id      BIGINT NOT NULL,
    purchasing_id   BIGINT,
    source          VARCHAR(20) NOT NULL, -- AWAL | PEMBELIAN | MANUAL
    supplier_price  NUMERIC,
    harga_jual_1    NUMERIC,
    mark_up_1       NUMERIC,
    harga_jual_2    NUMERIC,
    mark_up_2       NUMERIC,
    harga_jual_3    NUMERIC,
    mark_up_3       NUMERIC,
    created_at      TIMESTAMP,
    updated_at      TIMESTAMP,
    voided_at       TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_price_history_latest
    ON product_price_history (product_id, history_id DESC) WHERE voided_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_price_history_purchasing
    ON product_price_history (purchasing_id);

-- Starting point: one AWAL row per live product that has no history yet. Tiers follow product_prices_id order.
INSERT INTO product_price_history (history_id, product_id, source, supplier_price,
                                   harga_jual_1, mark_up_1, harga_jual_2, mark_up_2, harga_jual_3, mark_up_3,
                                   created_at, updated_at)
SELECT nextval('product_price_history_sequences'), p.product_id, 'AWAL', p.supplier_price,
       t.harga_jual_1, t.mark_up_1, t.harga_jual_2, t.mark_up_2, t.harga_jual_3, t.mark_up_3,
       now(), now()
FROM product p
LEFT JOIN (
    SELECT product_id,
           MAX(price) FILTER (WHERE tier = 1)      AS harga_jual_1,
           MAX(percentage) FILTER (WHERE tier = 1) AS mark_up_1,
           MAX(price) FILTER (WHERE tier = 2)      AS harga_jual_2,
           MAX(percentage) FILTER (WHERE tier = 2) AS mark_up_2,
           MAX(price) FILTER (WHERE tier = 3)      AS harga_jual_3,
           MAX(percentage) FILTER (WHERE tier = 3) AS mark_up_3
    FROM (SELECT product_id, price, percentage,
                 row_number() OVER (PARTITION BY product_id ORDER BY product_prices_id) AS tier
          FROM product_prices) ranked
    GROUP BY product_id
) t ON t.product_id = p.product_id
WHERE p.deleted_at IS NULL
  AND NOT EXISTS (SELECT 1 FROM product_price_history h WHERE h.product_id = p.product_id);
