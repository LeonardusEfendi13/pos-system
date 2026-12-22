package com.pos.posApps.Service;

import com.pos.posApps.DTO.Dtos.*;
import com.pos.posApps.DTO.Enum.EnumRole.Roles;
import com.pos.posApps.Entity.*;
import com.pos.posApps.Repository.ProductPricesRepository;
import com.pos.posApps.Repository.ProductRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Price history through the real product and pembelian services.
 * Runs against the local Postgres and rolls back, so no data is left behind.
 */
@SpringBootTest
@Transactional
class PriceRollbackScenarioTest {

    private static final long CLIENT = 987_001L;
    private static final BigDecimal LINE_MARKUP = BigDecimal.valueOf(20);

    @Autowired
    ProductService productService;

    @Autowired
    PembelianService pembelianService;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    ProductPricesRepository productPricesRepository;

    @Autowired
    EntityManagerFactory entityManagerFactory;

    @PersistenceContext
    EntityManager em;

    private ClientEntity client;
    private AccountEntity account;
    private SupplierEntity supplier;

    @BeforeEach
    void seed() {
        client = new ClientEntity();
        client.setClientId(CLIENT);
        client.setName("Price test");
        em.persist(client);

        account = new AccountEntity();
        account.setName("Price test");
        account.setUsername("price-test-" + CLIENT);
        account.setRole(Roles.SUPER_ADMIN);
        account.setClientEntity(client);
        em.persist(account);

        supplier = new SupplierEntity();
        supplier.setSupplierName("Price test");
        supplier.setClientEntity(client);
        em.persist(supplier);
        em.flush();
    }

    @Test
    void creatingEditingAndBuyingAProductRecordsItsPrices() {
        Long id = newProduct("A", 45_000, 50_000);
        assertEquals(List.of("MANUAL"), sources(id));

        editProduct(id, "A renamed", 45_000, 50_000);
        assertEquals(List.of("MANUAL"), sources(id), "a rename records nothing");

        editProduct(id, "A renamed", 46_000, 51_000);
        assertEquals(List.of("MANUAL", "MANUAL"), sources(id));

        buy("INV-1", line(id, 50_000, 55_000));
        assertEquals(List.of("MANUAL", "MANUAL", "PEMBELIAN"), sources(id));
        assertPrices(id, 50_000, 55_000);
    }

    @Test
    void deletingAPembelianRestoresThePreviousPrice() {
        Long id = newProduct("A", 45_000, 50_000);
        Long purchase = buy("INV-1", line(id, 50_000, 55_000));

        delete(purchase);

        assertPrices(id, 45_000, 50_000);
        assertStock(id, 10);
    }

    @Test
    void deletingTheOlderPembelianKeepsTheNewerPrice() {
        Long id = newProduct("A", 45_000, 50_000);
        Long first = buy("INV-1", line(id, 50_000, 55_000));
        buy("INV-2", line(id, 60_000, 66_000));

        delete(first);

        assertPrices(id, 60_000, 66_000);
    }

    @Test
    void deletingNewestFirstStepsBackThroughThePrices() {
        Long id = newProduct("A", 45_000, 50_000);
        Long first = buy("INV-1", line(id, 50_000, 55_000));
        Long second = buy("INV-2", line(id, 60_000, 66_000));

        delete(second);
        assertPrices(id, 50_000, 55_000);

        delete(first);
        assertPrices(id, 45_000, 50_000);
    }

    @Test
    void aManualPriceSurvivesDeletingAnEarlierPembelian() {
        Long id = newProduct("A", 45_000, 50_000);
        Long purchase = buy("INV-1", line(id, 50_000, 55_000));
        editProduct(id, "Price test A", 52_000, 58_000);

        delete(purchase);

        assertPrices(id, 52_000, 58_000);
    }

    @Test
    void aRenameAfterThePembelianDoesNotBlockTheRollback() {
        Long id = newProduct("A", 45_000, 50_000);
        Long purchase = buy("INV-1", line(id, 50_000, 55_000));
        editProduct(id, "Price test renamed", 50_000, 55_000);

        delete(purchase);

        assertPrices(id, 45_000, 50_000);
        assertStock(id, 10);
    }

    @Test
    void allTiersAndMarkupsReturnAndFewerTiersDoNotFail() {
        Long three = newProduct("A", 45_000, 50_000, 49_000, 48_000);
        Long one = newProduct("B", 20_000, 25_000);
        Long purchase = buy("INV-1", line(three, 50_000, 55_000, 54_000, 53_000), line(one, 22_000, 27_000));

        assertMarkups(three, 20, 20, 20);

        delete(purchase);

        assertPrices(three, 45_000, 50_000, 49_000, 48_000);
        assertMarkups(three, 10, 10, 10);
        assertPrices(one, 20_000, 25_000);
        assertMarkups(one, 10);
    }

    @Test
    void aZeroTierIsIgnoredOnlyWhenTheLineNeverCarriedIt() {
        Long first = newProduct("A", 45_000, 50_000, 49_000);
        Long added = newProduct("B", 20_000, 25_000, 24_000);
        Long purchase = buy("INV-1", line(first, 50_000, 55_000, 54_000));

        // Tier 2 was on the first line, so its 0 is written; the added line never had it
        edit(purchase, "INV-1", line(first, 50_000, 55_000), line(added, 22_000, 27_000));

        assertPrices(first, 50_000, 55_000, 0);
        assertPrices(added, 22_000, 27_000, 24_000);
    }

    @Test
    void aFailedProductEditIsRolledBack() {
        Long id = newProduct("A", 45_000, 50_000);
        EditProductRequest req = new EditProductRequest();
        req.setProductId(id);
        req.setShortName("PRICE-A");
        req.setFullName("Price test A");
        req.setSupplierPrice(BigDecimal.valueOf(99_000));
        req.setSupplierId(supplier.getSupplierId());
        req.setStock(10L);
        req.setCategoryId(-5L);
        req.setProductPricesDTO(tiers(99_500));

        assertFalse(productService.editProducts(req, client).isStatus());

        EntityManagerHolder holder = (EntityManagerHolder) TransactionSynchronizationManager.getResource(entityManagerFactory);
        assertTrue(holder.getEntityManager().getTransaction().getRollbackOnly());
    }

    @Test
    void deletingAPembelianWithoutHistoryLeavesThePriceAlone() {
        Long id = newProduct("A", 45_000, 50_000);
        Long purchase = buy("INV-1", line(id, 50_000, 55_000));
        forgetHistory(purchase);

        delete(purchase);

        assertPrices(id, 50_000, 55_000);
        assertStock(id, 10);
    }

    @Test
    void removingAProductFromAPembelianRestoresItsPrice() {
        Long kept = newProduct("A", 45_000, 50_000);
        Long removed = newProduct("B", 20_000, 25_000);
        Long purchase = buy("INV-1", line(kept, 50_000, 55_000), line(removed, 22_000, 27_000));

        edit(purchase, "INV-1", line(kept, 50_000, 55_000));

        assertPrices(kept, 50_000, 55_000);
        assertPrices(removed, 20_000, 25_000);
        assertStock(removed, 10);
    }

    @Test
    void editingAPembelianUpdatesItsRowInPlace() {
        Long id = newProduct("A", 45_000, 50_000);
        Long purchase = buy("INV-1", line(id, 50_000, 55_000));

        edit(purchase, "INV-1", line(id, 51_000, 56_000));
        assertPrices(id, 51_000, 56_000);
        assertEquals(List.of("MANUAL", "PEMBELIAN"), sources(id));

        delete(purchase);
        assertPrices(id, 45_000, 50_000);
    }

    @Test
    void editingAnOlderPembelianKeepsTheNewerPrice() {
        Long id = newProduct("A", 45_000, 50_000);
        Long first = buy("INV-1", line(id, 50_000, 55_000));
        Long second = buy("INV-2", line(id, 60_000, 66_000));

        edit(first, "INV-1", line(id, 51_000, 56_000));
        assertPrices(id, 60_000, 66_000);

        delete(second);
        assertPrices(id, 51_000, 56_000);
    }

    @Test
    void aProductAddedByEditIsRolledBackOnDelete() {
        Long first = newProduct("A", 45_000, 50_000);
        Long added = newProduct("B", 20_000, 25_000);
        Long purchase = buy("INV-1", line(first, 50_000, 55_000));

        edit(purchase, "INV-1", line(first, 50_000, 55_000), line(added, 22_000, 27_000));
        assertPrices(added, 22_000, 27_000);

        delete(purchase);
        assertPrices(added, 20_000, 25_000);
    }

    @Test
    void editingAPembelianWithoutHistoryRecordsOnlyRealPriceChanges() {
        Long id = newProduct("A", 45_000, 50_000);
        Long purchase = buy("INV-1", line(id, 50_000, 55_000));
        forgetHistory(purchase);

        edit(purchase, "INV-1", line(id, 50_000, 55_000));
        assertEquals(List.of("MANUAL"), sources(id));
        // The latest row is still the price before the pembelian, so nothing may be copied from it
        assertPrices(id, 50_000, 55_000);

        edit(purchase, "INV-1", line(id, 51_000, 56_000));
        assertEquals(List.of("MANUAL", "PEMBELIAN"), sources(id));
        assertPrices(id, 51_000, 56_000);
    }

    // ---- helpers ----

    private void edit(Long purchasingId, String number, PurchasingDetailDTO... lines) {
        ResponseInBoolean response = pembelianService.editTransaction(purchasingId, request(number, lines), account);
        assertTrue(response.isStatus(), response.getMessage());
        nextRequest();
    }

    private void delete(Long purchasingId) {
        assertTrue(pembelianService.deletePurchasing(purchasingId, client));
        nextRequest();
    }

    /** Looks like a pembelian saved before the history table existed. */
    private void forgetHistory(Long purchasingId) {
        em.createQuery("DELETE FROM ProductPriceHistoryEntity h WHERE h.purchasingId = :id")
                .setParameter("id", purchasingId)
                .executeUpdate();
        nextRequest();
    }

    private void assertMarkups(Long productId, long... markups) {
        List<ProductPricesEntity> prices =
                productPricesRepository.findAllByProductEntity_ProductIdOrderByProductPricesIdAsc(productId);
        assertEquals(markups.length, prices.size());
        for (int i = 0; i < markups.length; i++) {
            assertEquals(0, BigDecimal.valueOf(markups[i]).compareTo(prices.get(i).getPercentage()),
                    "markup " + (i + 1) + " was " + prices.get(i).getPercentage());
        }
    }

    private void assertStock(Long productId, long stock) {
        assertEquals(stock, productRepository.findById(productId).orElseThrow().getStock());
    }

    private Long newProduct(String code, long supplierPrice, long... tierPrices) {
        CreateProductRequest req = new CreateProductRequest();
        req.setShortName("PRICE-" + code);
        req.setFullName("Price test " + code);
        req.setSupplierPrice(BigDecimal.valueOf(supplierPrice));
        req.setSupplierId(supplier.getSupplierId());
        req.setStock(10L);
        req.setMinimumStock(1L);
        req.setProductPricesDTO(tiers(tierPrices));

        ResponseInBoolean response = productService.insertProducts(req, client);
        assertTrue(response.isStatus(), response.getMessage());
        nextRequest();
        return productRepository.findByShortNameAndClientEntity_ClientIdAndDeletedAtIsNull(req.getShortName(), CLIENT)
                .getProductId();
    }

    private void editProduct(Long id, String fullName, long supplierPrice, long... tierPrices) {
        ProductEntity product = productRepository.findById(id).orElseThrow();
        EditProductRequest req = new EditProductRequest();
        req.setProductId(id);
        req.setShortName(product.getShortName());
        req.setFullName(fullName);
        req.setSupplierPrice(BigDecimal.valueOf(supplierPrice));
        req.setSupplierId(supplier.getSupplierId());
        req.setStock(product.getStock());
        req.setMinimumStock(1L);
        // The master barang screen sends the stored markups back
        List<ProductPricesDTO> tiers = tiers(tierPrices);
        List<ProductPricesEntity> stored =
                productPricesRepository.findAllByProductEntity_ProductIdOrderByProductPricesIdAsc(id);
        for (int i = 0; i < stored.size() && i < tiers.size(); i++) {
            tiers.get(i).setPercentage(stored.get(i).getPercentage());
        }
        req.setProductPricesDTO(tiers);
        nextRequest();

        ResponseInBoolean response = productService.editProducts(req, client);
        assertTrue(response.isStatus(), response.getMessage());
        nextRequest();
    }

    private Long buy(String number, PurchasingDetailDTO... lines) {
        ResponseInBoolean response = pembelianService.createTransaction(request(number, lines), account);
        assertTrue(response.isStatus(), response.getMessage());
        nextRequest();
        return em.createQuery("SELECT p.purchasingId FROM PurchasingEntity p WHERE p.purchasingNumber = :number"
                        + " AND p.clientEntity.clientId = :client", Long.class)
                .setParameter("number", number)
                .setParameter("client", CLIENT)
                .getSingleResult();
    }

    private CreatePurchasingRequest request(String number, PurchasingDetailDTO... lines) {
        CreatePurchasingRequest req = new CreatePurchasingRequest();
        req.setPurchasingNumber(number);
        req.setSupplierId(supplier.getSupplierId());
        req.setPembelianDetailDTOS(new ArrayList<>(List.of(lines)));
        req.setSubtotal(BigDecimal.ZERO);
        req.setTotalPrice(BigDecimal.ZERO);
        req.setTotalDisc(BigDecimal.ZERO);
        req.setPoDate("2026-12-22");
        req.setCash(true);
        return req;
    }

    /** One line as the screen sends it: unused tiers are 0, not null. */
    private PurchasingDetailDTO line(Long productId, long price, long... tierPrices) {
        PurchasingDetailDTO line = new PurchasingDetailDTO();
        line.setProductId(productId);
        line.setName(productRepository.findById(productId).orElseThrow().getFullName());
        line.setQty(2L);
        line.setPrice(BigDecimal.valueOf(price));
        line.setDiscAmount(BigDecimal.ZERO);
        line.setTotal(BigDecimal.valueOf(price * 2));
        line.setHargaJual1(tier(tierPrices, 0));
        line.setMarkup1(LINE_MARKUP);
        line.setHargaJual2(tier(tierPrices, 1));
        line.setMarkup2(tierPrices.length > 1 ? LINE_MARKUP : BigDecimal.ZERO);
        line.setHargaJual3(tier(tierPrices, 2));
        line.setMarkup3(tierPrices.length > 2 ? LINE_MARKUP : BigDecimal.ZERO);
        return line;
    }

    private static BigDecimal tier(long[] prices, int index) {
        return index < prices.length ? BigDecimal.valueOf(prices[index]) : BigDecimal.ZERO;
    }

    private static List<ProductPricesDTO> tiers(long... prices) {
        List<ProductPricesDTO> tiers = new ArrayList<>();
        for (long price : prices) {
            tiers.add(new ProductPricesDTO(null, null, BigDecimal.TEN, BigDecimal.valueOf(price), 1L));
        }
        return tiers;
    }

    /** Each service call is its own request in production: flush and forget what was loaded. */
    private void nextRequest() {
        em.flush();
        em.clear();
    }

    private List<String> sources(Long productId) {
        return em.createQuery("SELECT CAST(h.source AS string) FROM ProductPriceHistoryEntity h"
                        + " WHERE h.productId = :id AND h.voidedAt IS NULL ORDER BY h.historyId", String.class)
                .setParameter("id", productId)
                .getResultList();
    }

    private void assertPrices(Long productId, long supplierPrice, long... tierPrices) {
        nextRequest();
        ProductEntity product = productRepository.findById(productId).orElseThrow();
        assertEquals(0, BigDecimal.valueOf(supplierPrice).compareTo(product.getSupplierPrice()),
                "supplier price was " + product.getSupplierPrice());
        List<ProductPricesEntity> prices =
                productPricesRepository.findAllByProductEntity_ProductIdOrderByProductPricesIdAsc(productId);
        assertEquals(tierPrices.length, prices.size());
        for (int i = 0; i < tierPrices.length; i++) {
            assertEquals(0, BigDecimal.valueOf(tierPrices[i]).compareTo(prices.get(i).getPrice()),
                    "harga jual " + (i + 1) + " was " + prices.get(i).getPrice());
        }
    }
}
