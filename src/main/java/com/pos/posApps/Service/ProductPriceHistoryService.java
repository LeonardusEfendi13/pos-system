package com.pos.posApps.Service;

import com.pos.posApps.DTO.Dtos.PurchasingDetailDTO;
import com.pos.posApps.DTO.Enum.PriceHistorySource;
import com.pos.posApps.Entity.ProductEntity;
import com.pos.posApps.Entity.ProductPriceHistoryEntity;
import com.pos.posApps.Entity.ProductPricesEntity;
import com.pos.posApps.Entity.PurchasingDetailEntity;
import com.pos.posApps.Repository.ProductPriceHistoryRepository;
import com.pos.posApps.Repository.ProductPricesRepository;
import com.pos.posApps.Repository.ProductRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

import static com.pos.posApps.Util.Generator.getCurrentTimestamp;

/**
 * Keeps product_price_history. Every method runs inside the caller's transaction,
 * so price, stock and history commit or roll back together.
 */
@Service
public class ProductPriceHistoryService {

    @Autowired
    ProductPriceHistoryRepository historyRepository;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    ProductPricesRepository productPricesRepository;

    /** The product's current prices as an unsaved history row. */
    public ProductPriceHistoryEntity snapshot(ProductEntity product) {
        ProductPriceHistoryEntity row = new ProductPriceHistoryEntity();
        row.setProductId(product.getProductId());
        row.setSupplierPrice(product.getSupplierPrice());

        List<ProductPricesEntity> prices = findPrices(product.getProductId());
        if (prices.size() >= 1) {
            row.setHargaJual1(prices.get(0).getPrice());
            row.setMarkUp1(prices.get(0).getPercentage());
        }
        if (prices.size() >= 2) {
            row.setHargaJual2(prices.get(1).getPrice());
            row.setMarkUp2(prices.get(1).getPercentage());
        }
        if (prices.size() >= 3) {
            row.setHargaJual3(prices.get(2).getPrice());
            row.setMarkUp3(prices.get(2).getPercentage());
        }
        return row;
    }

    public void recordManual(ProductEntity product) {
        save(snapshot(product), PriceHistorySource.MANUAL, null);
    }

    /** {@code before} is the snapshot taken before the edit. */
    public void recordManualIfChanged(ProductEntity product, ProductPriceHistoryEntity before) {
        ProductPriceHistoryEntity after = snapshot(product);
        if (!samePrices(before, after)) {
            save(after, PriceHistorySource.MANUAL, null);
        }
    }

    /** Call after the pembelian has written the new price to the product. */
    public void recordPurchase(ProductEntity product, Long purchasingId) {
        save(snapshot(product), PriceHistorySource.PEMBELIAN, purchasingId);
    }

    /** A product added to an existing pembelian: current prices overlaid with the line's prices. */
    public void addPurchase(ProductEntity product, Long purchasingId, PurchasingDetailDTO line) {
        ProductPriceHistoryEntity row = snapshot(product);
        overlay(row, line, null);
        save(row, PriceHistorySource.PEMBELIAN, purchasingId);
    }

    /**
     * A product that stays on an edited pembelian. A pembelian saved before the history existed
     * has no row, so one is added only when the line's price actually changed.
     * Returns false when nothing was written.
     */
    public boolean updatePurchase(ProductEntity product, Long purchasingId,
                               PurchasingDetailDTO line, PurchasingDetailEntity oldLine) {
        List<ProductPriceHistoryEntity> rows = historyRepository
                .findAllByPurchasingIdAndVoidedAtIsNull(purchasingId)
                .stream()
                .filter(row -> row.getProductId().equals(product.getProductId()))
                .toList();

        if (rows.isEmpty()) {
            if (!priceChanged(line, oldLine)) {
                return false;
            }
            addPurchase(product, purchasingId, line);
            return true;
        }

        rows.forEach(row -> overlay(row, line, oldLine));
        historyRepository.saveAll(rows);
        return true;
    }

    /** Voids every row of a pembelian and returns the affected product ids. */
    public Set<Long> voidByPurchasing(Long purchasingId) {
        return voidRows(historyRepository.findAllByPurchasingIdAndVoidedAtIsNull(purchasingId));
    }

    /** Voids the rows of products removed from a pembelian and returns the ids that had one. */
    public Set<Long> voidByPurchasingAndProducts(Long purchasingId, Collection<Long> productIds) {
        return voidRows(historyRepository.findAllByPurchasingIdAndVoidedAtIsNull(purchasingId)
                .stream()
                .filter(row -> productIds.contains(row.getProductId()))
                .toList());
    }

    /**
     * Copies each product's latest row to the product and its price tiers.
     * Products without history and tiers that do not exist are skipped; maximal_count is not touched.
     */
    public void syncActivePrice(Collection<Long> productIds) {
        if (productIds.isEmpty()) {
            return;
        }

        Map<Long, ProductPriceHistoryEntity> latest = historyRepository.findLatestByProductIds(productIds)
                .stream()
                .collect(Collectors.toMap(ProductPriceHistoryEntity::getProductId, row -> row));

        for (ProductEntity product : productRepository.findAllByProductIdInAndDeletedAtIsNull(new HashSet<>(latest.keySet()))) {
            ProductPriceHistoryEntity row = latest.get(product.getProductId());
            product.setSupplierPrice(row.getSupplierPrice());
            productRepository.save(product);

            List<ProductPricesEntity> prices = findPrices(product.getProductId());
            applyTier(prices, 0, row.getHargaJual1(), row.getMarkUp1());
            applyTier(prices, 1, row.getHargaJual2(), row.getMarkUp2());
            applyTier(prices, 2, row.getHargaJual3(), row.getMarkUp3());
            productPricesRepository.saveAll(prices);
        }
    }

    private List<ProductPricesEntity> findPrices(Long productId) {
        return productPricesRepository.findAllByProductEntity_ProductIdOrderByProductPricesIdAsc(productId);
    }

    private void save(ProductPriceHistoryEntity row, PriceHistorySource source, Long purchasingId) {
        row.setSource(source);
        row.setPurchasingId(purchasingId);
        historyRepository.save(row);
    }

    private Set<Long> voidRows(List<ProductPriceHistoryEntity> rows) {
        rows.forEach(row -> row.setVoidedAt(getCurrentTimestamp()));
        historyRepository.saveAll(rows);
        return rows.stream().map(ProductPriceHistoryEntity::getProductId).collect(Collectors.toSet());
    }

    private static void applyTier(List<ProductPricesEntity> prices, int index, BigDecimal price, BigDecimal markUp) {
        // Both null means the tier did not exist when the row was written
        if (index >= prices.size() || (price == null && markUp == null)) {
            return;
        }
        prices.get(index).setPrice(price);
        prices.get(index).setPercentage(markUp);
    }

    /**
     * Writes the line's prices into the row. The screen sends 0 for a tier it does not use,
     * so a 0 is ignored unless the line already carried that tier.
     */
    private static void overlay(ProductPriceHistoryEntity row, PurchasingDetailDTO line, PurchasingDetailEntity oldLine) {
        if (line.getPrice() != null) {
            row.setSupplierPrice(line.getPrice());
        }
        if (setsTier(line.getHargaJual1(), oldLine == null ? null : oldLine.getHargaJual1())) {
            row.setHargaJual1(line.getHargaJual1());
            row.setMarkUp1(line.getMarkup1());
        }
        if (setsTier(line.getHargaJual2(), oldLine == null ? null : oldLine.getHargaJual2())) {
            row.setHargaJual2(line.getHargaJual2());
            row.setMarkUp2(line.getMarkup2());
        }
        if (setsTier(line.getHargaJual3(), oldLine == null ? null : oldLine.getHargaJual3())) {
            row.setHargaJual3(line.getHargaJual3());
            row.setMarkUp3(line.getMarkup3());
        }
    }

    private static boolean setsTier(BigDecimal value, BigDecimal oldValue) {
        return value != null && (oldValue != null || value.signum() != 0);
    }

    private static boolean priceChanged(PurchasingDetailDTO line, PurchasingDetailEntity oldLine) {
        if (oldLine == null) {
            return true;
        }
        return differs(line.getPrice(), oldLine.getPrice())
                || differs(line.getHargaJual1(), oldLine.getHargaJual1())
                || differs(line.getHargaJual2(), oldLine.getHargaJual2())
                || differs(line.getHargaJual3(), oldLine.getHargaJual3());
    }

    /** A missing new value writes nothing, so it is not a change. */
    private static boolean differs(BigDecimal value, BigDecimal oldValue) {
        return value != null && !sameNumber(value, oldValue);
    }

    private static boolean samePrices(ProductPriceHistoryEntity a, ProductPriceHistoryEntity b) {
        return sameNumber(a.getSupplierPrice(), b.getSupplierPrice())
                && sameNumber(a.getHargaJual1(), b.getHargaJual1())
                && sameNumber(a.getMarkUp1(), b.getMarkUp1())
                && sameNumber(a.getHargaJual2(), b.getHargaJual2())
                && sameNumber(a.getMarkUp2(), b.getMarkUp2())
                && sameNumber(a.getHargaJual3(), b.getHargaJual3())
                && sameNumber(a.getMarkUp3(), b.getMarkUp3());
    }

    // compareTo, because equals treats 50000 and 50000.00 as different; null counts as 0
    private static boolean sameNumber(BigDecimal a, BigDecimal b) {
        return Objects.requireNonNullElse(a, BigDecimal.ZERO)
                .compareTo(Objects.requireNonNullElse(b, BigDecimal.ZERO)) == 0;
    }
}
