package com.pos.posApps.Service;

import com.pos.posApps.DTO.Dtos.*;
import com.pos.posApps.DTO.Enum.EnumRole.Roles;
import com.pos.posApps.Entity.*;
import com.pos.posApps.Repository.ProductPricesRepository;
import com.pos.posApps.Repository.ProductRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Price history through the real product and pembelian services.
 * Runs against the local Postgres and rolls back, so no data is left behind.
 */
@SpringBootTest
@Transactional
class PriceRollbackScenarioTest {

    private static final long CLIENT = 987_001L;

    @Autowired
    ProductService productService;

    @Autowired
    PembelianService pembelianService;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    ProductPricesRepository productPricesRepository;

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

    // ---- helpers ----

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
        req.setProductPricesDTO(tiers(tierPrices));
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
        line.setMarkup1(BigDecimal.TEN);
        line.setHargaJual2(tier(tierPrices, 1));
        line.setMarkup2(tierPrices.length > 1 ? BigDecimal.TEN : BigDecimal.ZERO);
        line.setHargaJual3(tier(tierPrices, 2));
        line.setMarkup3(tierPrices.length > 2 ? BigDecimal.TEN : BigDecimal.ZERO);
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
