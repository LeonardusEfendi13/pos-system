package com.pos.posApps.Service;

import com.pos.posApps.Entity.ProductEntity;
import com.pos.posApps.Entity.ProductPriceHistoryEntity;
import com.pos.posApps.Entity.ProductPricesEntity;
import com.pos.posApps.Repository.ProductPricesRepository;
import com.pos.posApps.Repository.ProductRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Runs against the local Postgres and rolls back, so no data is left behind. */
@SpringBootTest
@Transactional
class ProductPriceHistoryServiceTest {

    private static final long PURCHASING_ONE = 987_901L;
    private static final long PURCHASING_TWO = 987_902L;

    @Autowired
    ProductPriceHistoryService service;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    ProductPricesRepository productPricesRepository;

    @PersistenceContext
    EntityManager em;

    @Test
    void voidingTheLatestPurchaseRestoresThePreviousPrice() {
        ProductEntity product = product(45_000, 50_000, 49_000);
        service.recordManual(product);
        reprice(product, 50_000, 55_000, 54_000);
        service.recordPurchase(product, PURCHASING_ONE);

        service.syncActivePrice(service.voidByPurchasing(PURCHASING_ONE));

        assertPrices(product, 45_000, 50_000, 49_000);
    }

    @Test
    void voidingAnOlderPurchaseKeepsTheNewerPrice() {
        ProductEntity product = product(45_000, 50_000);
        service.recordManual(product);
        reprice(product, 50_000, 55_000);
        service.recordPurchase(product, PURCHASING_ONE);
        reprice(product, 60_000, 66_000);
        service.recordPurchase(product, PURCHASING_TWO);

        service.syncActivePrice(service.voidByPurchasing(PURCHASING_ONE));
        assertPrices(product, 60_000, 66_000);

        service.syncActivePrice(service.voidByPurchasing(PURCHASING_TWO));
        assertPrices(product, 45_000, 50_000);
    }

    @Test
    void aProductWithoutHistoryKeepsItsPrice() {
        ProductEntity product = product(45_000, 50_000);

        service.syncActivePrice(Set.of(product.getProductId()));

        assertPrices(product, 45_000, 50_000);
    }

    @Test
    void anEditThatOnlyChangesTheScaleIsNotRecorded() {
        ProductEntity product = product(45_000, 50_000);
        ProductPriceHistoryEntity before = service.snapshot(product);
        product.setSupplierPrice(new BigDecimal("45000.00"));

        service.recordManualIfChanged(product, before);

        assertEquals(0L, em.createQuery("SELECT COUNT(h) FROM ProductPriceHistoryEntity h WHERE h.productId = :id", Long.class)
                .setParameter("id", product.getProductId())
                .getSingleResult());
    }

    private ProductEntity product(long supplierPrice, long... tierPrices) {
        ProductEntity product = new ProductEntity();
        product.setShortName("HIST-TEST");
        product.setFullName("History test");
        product.setSupplierPrice(BigDecimal.valueOf(supplierPrice));
        product.setStock(0L);
        productRepository.save(product);
        for (long tierPrice : tierPrices) {
            ProductPricesEntity price = new ProductPricesEntity();
            price.setProductEntity(product);
            price.setPrice(BigDecimal.valueOf(tierPrice));
            price.setPercentage(BigDecimal.TEN);
            price.setMaximalCount(1L);
            productPricesRepository.save(price);
        }
        return product;
    }

    private void reprice(ProductEntity product, long supplierPrice, long... tierPrices) {
        product.setSupplierPrice(BigDecimal.valueOf(supplierPrice));
        List<ProductPricesEntity> prices = prices(product);
        for (int i = 0; i < tierPrices.length; i++) {
            prices.get(i).setPrice(BigDecimal.valueOf(tierPrices[i]));
        }
        productPricesRepository.saveAll(prices);
    }

    private List<ProductPricesEntity> prices(ProductEntity product) {
        return productPricesRepository.findAllByProductEntity_ProductIdOrderByProductPricesIdAsc(product.getProductId());
    }

    private void assertPrices(ProductEntity product, long supplierPrice, long... tierPrices) {
        em.flush();
        em.clear();
        ProductEntity stored = productRepository.findById(product.getProductId()).orElseThrow();
        assertEquals(0, BigDecimal.valueOf(supplierPrice).compareTo(stored.getSupplierPrice()), "supplier price");
        List<ProductPricesEntity> prices = prices(stored);
        assertEquals(tierPrices.length, prices.size());
        for (int i = 0; i < tierPrices.length; i++) {
            assertEquals(0, BigDecimal.valueOf(tierPrices[i]).compareTo(prices.get(i).getPrice()), "harga jual " + (i + 1));
        }
    }
}
