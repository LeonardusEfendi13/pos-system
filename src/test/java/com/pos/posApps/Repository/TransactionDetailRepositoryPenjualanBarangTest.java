package com.pos.posApps.Repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Runs against the local Postgres configured in application.properties (like PosAppsApplicationTests).
 * Everything is seeded inside the test transaction and rolled back, so no data is left behind.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class TransactionDetailRepositoryPenjualanBarangTest {

    private static final long CLIENT = 987_001L;
    private static final long OTHER_CLIENT = 987_002L;

    private static final long SUPPLIER_ONE = 987_101L;
    private static final long SUPPLIER_TWO = 987_102L;

    private static final long P_OLI = 987_201L;
    private static final long P_NO_NAME = 987_202L;
    private static final long P_UNKNOWN = 987_203L;
    private static final long P_NET_ZERO = 987_204L;

    private static final LocalDateTime START = LocalDateTime.of(2026, 3, 1, 0, 0, 0);
    private static final LocalDateTime END = LocalDateTime.of(2026, 3, 31, 23, 59, 59);

    // The queries as they were before the optimisation; kept to prove the new ones return the same rows.
    private static final String LEGACY_PER_BARANG = """
            SELECT d.product_id AS product_id,
                COALESCE(NULLIF(p.full_name, ''), NULLIF(MAX(d.full_name), ''), NULLIF(p.short_name, ''),
                    NULLIF(MAX(d.short_name), ''), 'Tanpa nama') AS product_name,
                COALESCE(NULLIF(p.short_name, ''), NULLIF(MAX(d.short_name), ''), '') AS short_name,
                COALESCE(MAX(s.supplier_name), '') AS supplier_name,
                SUM(d.qty) AS qty, SUM(d.total_price) AS total_harga, SUM(COALESCE(d.total_profit, 0)) AS laba
            FROM transaction t
            JOIN transaction_detail d ON d.transaction_id = t.transaction_id
            LEFT JOIN product p ON p.product_id = d.product_id AND p.client_id = t.client_id
            LEFT JOIN supplier s ON s.supplier_id = p.supplier_id
            WHERE t.client_id = :clientId AND t.deleted_at IS NULL AND d.deleted_at IS NULL
              AND d.product_id IS NOT NULL AND t.created_at BETWEEN :startDate AND :endDate
              AND (:supplierId IS NULL OR p.supplier_id = :supplierId)
            GROUP BY d.product_id, p.full_name, p.short_name
            HAVING SUM(d.qty) > 0
            """;

    private static final String LEGACY_METODE = """
            SELECT d.product_id AS product_id,
                CASE WHEN t.is_cash = FALSE THEN 'credit'
                     WHEN tp.transaction_payment_id IS NOT NULL THEN COALESCE(NULLIF(LOWER(tp.payment_method_type), ''), 'cash')
                     ELSE COALESCE(NULLIF(LOWER(t.payment_method_type), ''), 'cash') END AS method_type,
                CASE WHEN t.is_cash = FALSE THEN COALESCE(NULLIF(t.payment_type_name, ''), 'Kredit')
                     WHEN tp.transaction_payment_id IS NOT NULL THEN COALESCE(NULLIF(tp.payment_type_name, ''), 'Cash')
                     ELSE COALESCE(NULLIF(t.payment_type_name, ''), 'Cash') END AS type_name,
                CASE WHEN t.is_cash = FALSE THEN COALESCE(NULLIF(t.payment_type_name, ''), 'Kredit')
                     WHEN tp.transaction_payment_id IS NOT NULL
                        THEN COALESCE(NULLIF(tp.payment_method_name, ''), NULLIF(tp.payment_type_name, ''), 'Cash')
                     ELSE COALESCE(NULLIF(t.payment_method_name, ''), NULLIF(t.payment_type_name, ''), 'Cash') END AS method_name,
                SUM(CASE WHEN t.is_cash = FALSE THEN COALESCE(d.total_price, 0)
                         WHEN tp.transaction_payment_id IS NOT NULL
                            THEN COALESCE(d.total_price, 0) * COALESCE(tp.amount, 0) / NULLIF(pay.pay_sum, 0)
                         ELSE COALESCE(d.total_price, 0) END) AS amount
            FROM transaction t
            JOIN transaction_detail d ON d.transaction_id = t.transaction_id
            LEFT JOIN product p ON p.product_id = d.product_id AND p.client_id = t.client_id
            LEFT JOIN transaction_payment tp ON tp.transaction_id = t.transaction_id AND t.is_cash = TRUE
            LEFT JOIN (SELECT transaction_id, SUM(amount) AS pay_sum FROM transaction_payment
                       GROUP BY transaction_id) pay ON pay.transaction_id = t.transaction_id
            WHERE t.client_id = :clientId AND t.deleted_at IS NULL AND d.deleted_at IS NULL
              AND d.product_id IS NOT NULL AND t.created_at BETWEEN :startDate AND :endDate
              AND (:supplierId IS NULL OR p.supplier_id = :supplierId)
            GROUP BY 1, 2, 3, 4
            """;

    @Autowired
    private TransactionDetailRepository repository;

    @PersistenceContext
    private EntityManager em;

    @BeforeEach
    void seed() {
        exec("INSERT INTO supplier (supplier_id, supplier_name, client_id) VALUES (%d, 'SUP SATU', %d)", SUPPLIER_ONE, CLIENT);
        exec("INSERT INTO supplier (supplier_id, supplier_name, client_id) VALUES (%d, 'SUP DUA', %d)", SUPPLIER_TWO, CLIENT);

        exec("INSERT INTO product (product_id, short_name, full_name, supplier_id, client_id) VALUES (%d, 'OLA', 'Oli A', %d, %d)",
                P_OLI, SUPPLIER_ONE, CLIENT);
        // Empty master names: the report must fall back to the names stored on the sold line.
        exec("INSERT INTO product (product_id, short_name, full_name, supplier_id, client_id) VALUES (%d, '', '', %d, %d)",
                P_NO_NAME, SUPPLIER_TWO, CLIENT);
        exec("INSERT INTO product (product_id, short_name, full_name, supplier_id, client_id) VALUES (%d, 'NZ', 'Net Zero', %d, %d)",
                P_NET_ZERO, SUPPLIER_ONE, CLIENT);
        // P_UNKNOWN has no product row at all.

        // T1: cash split over two payments (6000 cash + 4000 qris) for a 10000 line.
        transaction(987_301L, CLIENT, true, "cash", "Cash", "Cash", "2026-03-10 10:00:00", false);
        detail(987_401L, 987_301L, P_OLI, "OLA", "Oli A", 2, 10_000, 3_000, false);
        payment(987_501L, 987_301L, 6_000, 1, "cash", "Cash", "Cash");
        payment(987_502L, 987_301L, 4_000, 2, "qris", "QRIS", "Qris");

        // T2: cash without payment rows; method comes from the transaction header (transfer BCA).
        transaction(987_302L, CLIENT, true, "transfer", "Transfer", "BCA", "2026-03-11 10:00:00", false);
        detail(987_402L, 987_302L, P_OLI, "OLA", "Oli A", 1, 5_000, 1_000, false);
        detail(987_403L, 987_302L, P_NO_NAME, "BNG", "Beng", 3, 9_000, 900, false);

        // T3: credit sale of a product that is not in the product table.
        transaction(987_303L, CLIENT, false, null, "Kredit", null, "2026-03-12 10:00:00", false);
        detail(987_404L, 987_303L, P_UNKNOWN, "UNK", "Unknown Part", 1, 7_000, 700, false);

        // T4: soft-deleted transaction, must not count.
        transaction(987_304L, CLIENT, true, "cash", "Cash", "Cash", "2026-03-13 10:00:00", true);
        detail(987_405L, 987_304L, P_OLI, "OLA", "Oli A", 100, 1_000_000, 1, false);
        payment(987_503L, 987_304L, 1_000_000, 1, "cash", "Cash", "Cash");

        // T5: after the range, must not count (and its payment must not leak into other sums).
        transaction(987_305L, CLIENT, true, "cash", "Cash", "Cash", "2026-04-05 10:00:00", false);
        detail(987_406L, 987_305L, P_OLI, "OLA", "Oli A", 50, 500_000, 1, false);
        payment(987_504L, 987_305L, 500_000, 1, "cash", "Cash", "Cash");

        // T6: another client, must not count.
        transaction(987_306L, OTHER_CLIENT, true, "cash", "Cash", "Cash", "2026-03-14 10:00:00", false);
        detail(987_407L, 987_306L, P_OLI, "OLA", "Oli A", 70, 700_000, 1, false);

        // T7: soft-deleted line, plus a product whose quantities cancel out (sale and return).
        transaction(987_307L, CLIENT, true, "cash", "Cash", "Cash", "2026-03-15 10:00:00", false);
        detail(987_408L, 987_307L, P_OLI, "OLA", "Oli A", 40, 400_000, 1, true);
        detail(987_409L, 987_307L, P_NET_ZERO, "NZ", "Net Zero", 2, 500, 50, false);
        detail(987_410L, 987_307L, P_NET_ZERO, "NZ", "Net Zero", -2, -500, -50, false);
        payment(987_505L, 987_307L, 0, 1, "cash", "Cash", "Cash");

        em.flush();
    }

    @Test
    void sumsQtyOmzetAndLabaPerProductWithinRangeAndClient() {
        Map<Long, Object[]> rows = byProduct(repository.findPenjualanPerBarang(CLIENT, START, END, null));

        assertEquals(java.util.Set.of(P_OLI, P_NO_NAME, P_UNKNOWN), rows.keySet(),
                "deleted/out-of-range/other-client rows and net-zero products must be excluded");

        Object[] oli = rows.get(P_OLI);
        assertEquals("Oli A", oli[1]);
        assertEquals("OLA", oli[2]);
        assertEquals("SUP SATU", oli[3]);
        assertNum(3, oli[4]);
        assertNum(15_000, oli[5]);
        assertNum(4_000, oli[6]);
    }

    @Test
    void fallsBackToLineNamesWhenProductMasterIsMissingOrEmpty() {
        Map<Long, Object[]> rows = byProduct(repository.findPenjualanPerBarang(CLIENT, START, END, null));

        Object[] noName = rows.get(P_NO_NAME);
        assertEquals("Beng", noName[1]);
        assertEquals("BNG", noName[2]);
        assertEquals("SUP DUA", noName[3]);

        Object[] unknown = rows.get(P_UNKNOWN);
        assertEquals("Unknown Part", unknown[1]);
        assertEquals("UNK", unknown[2]);
        assertEquals("", unknown[3]);
    }

    @Test
    void supplierFilterKeepsOnlyThatSuppliersProducts() {
        assertEquals(java.util.Set.of(P_OLI),
                byProduct(repository.findPenjualanPerBarang(CLIENT, START, END, SUPPLIER_ONE)).keySet());
        assertEquals(java.util.Set.of(P_NO_NAME),
                byProduct(repository.findPenjualanPerBarang(CLIENT, START, END, SUPPLIER_TWO)).keySet());
        assertFalse(byProduct(repository.findPenjualanPerBarang(CLIENT, START, END, 111L)).containsKey(P_UNKNOWN),
                "a product without a master row never matches a supplier filter");
    }

    @Test
    void splitsPaymentsProportionallyAndIgnoresPaymentsOutsideTheRange() {
        Map<Long, Map<String, BigDecimal>> amounts = amountsByProduct(
                repository.findPenjualanMetodePerBarang(CLIENT, START, END, null));

        Map<String, BigDecimal> oli = amounts.get(P_OLI);
        assertNum(6_000, oli.get("cash|Cash|Cash"));
        assertNum(4_000, oli.get("qris|QRIS|Qris"));
        assertNum(5_000, oli.get("transfer|Transfer|BCA"));
        assertEquals(3, oli.size());

        assertNum(9_000, amounts.get(P_NO_NAME).get("transfer|Transfer|BCA"));
        assertNum(7_000, amounts.get(P_UNKNOWN).get("credit|Kredit|Kredit"));
    }

    @Test
    void metodeSupplierFilterMatchesTheProductQuery() {
        Map<Long, Map<String, BigDecimal>> amounts = amountsByProduct(
                repository.findPenjualanMetodePerBarang(CLIENT, START, END, SUPPLIER_TWO));

        assertEquals(java.util.Set.of(P_NO_NAME), amounts.keySet());
    }

    @Test
    void perBarangQueryReturnsExactlyWhatTheLegacyQueryReturned() {
        for (Long supplierId : new Long[]{null, SUPPLIER_ONE, SUPPLIER_TWO, 111L}) {
            assertEquals(
                    normalize(legacy(LEGACY_PER_BARANG, supplierId)),
                    normalize(repository.findPenjualanPerBarang(CLIENT, START, END, supplierId)),
                    "per-barang rows differ for supplier " + supplierId);
        }
    }

    @Test
    void metodeQueryReturnsExactlyWhatTheLegacyQueryReturned() {
        for (Long supplierId : new Long[]{null, SUPPLIER_ONE, SUPPLIER_TWO, 111L}) {
            assertEquals(
                    normalize(legacy(LEGACY_METODE, supplierId)),
                    normalize(repository.findPenjualanMetodePerBarang(CLIENT, START, END, supplierId)),
                    "payment rows differ for supplier " + supplierId);
        }
    }

    // ---- helpers ----

    @SuppressWarnings("unchecked")
    private List<Object[]> legacy(String sql, Long supplierId) {
        // Typed binding: Postgres cannot infer the type of an untyped NULL in "? IS NULL".
        return em.createNativeQuery(sql).unwrap(org.hibernate.query.NativeQuery.class)
                .setParameter("clientId", CLIENT)
                .setParameter("startDate", START)
                .setParameter("endDate", END)
                .setParameter("supplierId", supplierId, Long.class)
                .getResultList();
    }

    private static List<String> normalize(List<Object[]> rows) {
        List<String> out = new ArrayList<>();
        for (Object[] row : rows) {
            StringBuilder line = new StringBuilder();
            for (Object value : row) {
                line.append(value instanceof BigDecimal number
                        ? number.signum() == 0 ? "0" : number.stripTrailingZeros().toPlainString()
                        : String.valueOf(value)).append('|');
            }
            out.add(line.toString());
        }
        Collections.sort(out);
        return out;
    }

    private static Map<Long, Object[]> byProduct(List<Object[]> rows) {
        Map<Long, Object[]> map = new HashMap<>();
        for (Object[] row : rows) {
            map.put(((Number) row[0]).longValue(), row);
        }
        return map;
    }

    private static Map<Long, Map<String, BigDecimal>> amountsByProduct(List<Object[]> rows) {
        Map<Long, Map<String, BigDecimal>> map = new HashMap<>();
        for (Object[] row : rows) {
            map.computeIfAbsent(((Number) row[0]).longValue(), key -> new HashMap<>())
                    .put(row[1] + "|" + row[2] + "|" + row[3], (BigDecimal) row[4]);
        }
        return map;
    }

    private static void assertNum(long expected, Object actual) {
        assertEquals(0, BigDecimal.valueOf(expected).compareTo(new BigDecimal(actual.toString())),
                "expected " + expected + " but was " + actual);
    }

    private void transaction(long id, long clientId, boolean cash, String methodType, String typeName,
                             String methodName, String createdAt, boolean deleted) {
        exec("INSERT INTO transaction (transaction_id, client_id, is_cash, is_paid, paid_amount, payment_method_type,"
                        + " payment_type_name, payment_method_name) VALUES (%d, %d, %b, true, 0, %s, %s, %s)",
                id, clientId, cash, lit(methodType), lit(typeName), lit(methodName));
        // trigger_created_at overwrites created_at on INSERT, so set the dates afterwards.
        exec("UPDATE transaction SET created_at = '%s', deleted_at = %s WHERE transaction_id = %d",
                createdAt, deleted ? "'" + createdAt + "'" : "NULL", id);
    }

    private void detail(long id, long transactionId, long productId, String shortName, String fullName,
                        long qty, long totalPrice, long totalProfit, boolean deleted) {
        exec("INSERT INTO transaction_detail (transaction_detail_id, transaction_id, product_id, short_name, full_name,"
                        + " qty, total_price, total_profit, deleted_at) VALUES (%d, %d, %d, %s, %s, %d, %d, %d, %s)",
                id, transactionId, productId, lit(shortName), lit(fullName), qty, totalPrice, totalProfit,
                deleted ? "now()" : "NULL");
    }

    private void payment(long id, long transactionId, long amount, int order, String methodType,
                         String typeName, String methodName) {
        exec("INSERT INTO transaction_payment (transaction_payment_id, transaction_id, amount, sort_order,"
                        + " payment_method_type, payment_type_name, payment_method_name) VALUES (%d, %d, %d, %d, %s, %s, %s)",
                id, transactionId, amount, order, lit(methodType), lit(typeName), lit(methodName));
    }

    private static String lit(String value) {
        return value == null ? "NULL" : "'" + value.replace("'", "''") + "'";
    }

    private void exec(String sql, Object... args) {
        em.createNativeQuery(String.format(sql, args)).executeUpdate();
    }
}
