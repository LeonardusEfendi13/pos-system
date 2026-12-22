package com.pos.posApps.Service;

import com.pos.posApps.DTO.Dtos.*;
import com.pos.posApps.DTO.Enum.EnumRole.Roles;
import com.pos.posApps.Entity.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Client A must not read, change, delete or buy a product of client B.
 * Runs against the local Postgres and rolls back, so no data is left behind.
 */
@SpringBootTest
@Transactional
class ProductTenantScopeScenarioTest {

    private static final long CLIENT_A = 987_101L;
    private static final long CLIENT_B = 987_102L;
    private static final long UNKNOWN_ID = -5L;

    @Autowired
    ProductService productService;

    @Autowired
    PembelianService pembelianService;

    @Autowired
    EntityManagerFactory entityManagerFactory;

    @PersistenceContext
    EntityManager em;

    private Tenant a;
    private Tenant b;

    private record Tenant(ClientEntity client, AccountEntity account, SupplierEntity supplier) {
    }

    @BeforeEach
    void seed() {
        a = tenant(CLIENT_A, "A");
        b = tenant(CLIENT_B, "B");
        em.flush();
    }

    @Test
    void anotherClientCannotEditTheProduct() {
        Long id = newProduct(b, "B1");
        List<String> before = state(id);

        ResponseInBoolean response = productService.editProducts(edit(a, id), a.client());

        assertFalse(response.isStatus());
        assertEquals(before, state(id));
        assertEquals(
                productService.editProducts(edit(a, UNKNOWN_ID), a.client()).getMessage(),
                response.getMessage(),
                "must look the same as a product that does not exist");
    }

    @Test
    void anotherClientCannotDeleteTheProduct() {
        Long id = newProduct(b, "B1");
        List<String> before = state(id);

        boolean deleted = productService.deleteProducts(id, a.client().getClientId());

        assertFalse(deleted);
        assertEquals(before, state(id));
    }

    @Test
    void anotherClientCannotBuyTheProduct() {
        Long id = newProduct(b, "B1");
        List<String> before = state(id);

        ResponseInBoolean response = pembelianService.createTransaction(request(a, "INV-1", line(id)), a.account());

        assertFalse(response.isStatus());
        assertTrue(isRollbackOnly());
        assertEquals(before, state(id));
    }

    @Test
    void oneForeignLineRejectsTheWholePembelian() {
        Long own = newProduct(a, "A1");
        Long foreign = newProduct(b, "B1");
        List<String> before = state(foreign);

        ResponseInBoolean response = pembelianService.createTransaction(
                request(a, "INV-1", line(own), line(foreign)), a.account());

        assertFalse(response.isStatus());
        assertTrue(isRollbackOnly(), "the own line must not be committed");
        assertEquals(before, state(foreign));
    }

    @Test
    void anotherClientCannotAddTheProductByEditingAPembelian() {
        Long own = newProduct(a, "A1");
        Long foreign = newProduct(b, "B1");
        Long purchase = buy(a, "INV-1", line(own));
        List<String> before = state(foreign);

        ResponseInBoolean response = pembelianService.editTransaction(
                purchase, request(a, "INV-1", line(own), line(foreign)), a.account());

        assertFalse(response.isStatus());
        assertTrue(isRollbackOnly());
        assertEquals(before, state(foreign));
    }

    @Test
    void aConvertedPreorderIsRolledBackWhenTheFakturExists() {
        Long own = newProduct(a, "A1");
        buy(a, "INV-1", line(own));
        CreatePurchasingRequest req = converting(request(a, "INV-1", line(own)), newPreorder(a, own));

        assertFalse(pembelianService.createTransaction(req, a.account()).isStatus());

        assertTrue(isRollbackOnly());
    }

    @Test
    void aConvertedPreorderIsRolledBackWhenTheSupplierIsUnknown() {
        Long own = newProduct(a, "A1");
        CreatePurchasingRequest req = converting(request(a, "INV-1", line(own)), newPreorder(a, own));
        req.setSupplierId(UNKNOWN_ID);

        assertFalse(pembelianService.createTransaction(req, a.account()).isStatus());

        assertTrue(isRollbackOnly());
    }

    @Test
    void aProductEditWithAnUnknownSupplierIsRolledBack() {
        Long own = newProduct(a, "A1");
        EditProductRequest req = edit(a, own);
        req.setSupplierId(UNKNOWN_ID);

        assertFalse(productService.editProducts(req, a.client()).isStatus());

        assertTrue(isRollbackOnly(), "the kartu stok row must not be committed");
    }

    // ---- helpers ----

    private Tenant tenant(long clientId, String name) {
        ClientEntity client = new ClientEntity();
        client.setClientId(clientId);
        client.setName("Tenant " + name);
        em.persist(client);

        AccountEntity account = new AccountEntity();
        account.setName("Tenant " + name);
        account.setUsername("tenant-test-" + clientId);
        account.setRole(Roles.SUPER_ADMIN);
        account.setClientEntity(client);
        em.persist(account);

        SupplierEntity supplier = new SupplierEntity();
        supplier.setSupplierName("Tenant " + name);
        supplier.setClientEntity(client);
        em.persist(supplier);

        return new Tenant(client, account, supplier);
    }

    private Long newProduct(Tenant tenant, String code) {
        CreateProductRequest req = new CreateProductRequest();
        req.setShortName("TENANT-" + code);
        req.setFullName("Tenant test " + code);
        req.setSupplierPrice(BigDecimal.valueOf(45_000));
        req.setSupplierId(tenant.supplier().getSupplierId());
        req.setStock(10L);
        req.setMinimumStock(1L);
        req.setProductPricesDTO(tiers(50_000));

        ResponseInBoolean response = productService.insertProducts(req, tenant.client());
        assertTrue(response.isStatus(), response.getMessage());
        nextRequest();
        return em.createQuery("SELECT p.productId FROM ProductEntity p WHERE p.shortName = :name"
                        + " AND p.clientEntity.clientId = :client", Long.class)
                .setParameter("name", req.getShortName())
                .setParameter("client", tenant.client().getClientId())
                .getSingleResult();
    }

    private Long newPreorder(Tenant tenant, Long productId) {
        ProductEntity product = em.find(ProductEntity.class, productId);

        PreorderEntity preorder = new PreorderEntity();
        preorder.setSupplierEntity(em.find(SupplierEntity.class, tenant.supplier().getSupplierId()));
        preorder.setClientEntity(em.find(ClientEntity.class, tenant.client().getClientId()));
        preorder.setSubtotal(BigDecimal.ZERO);
        preorder.setTotalPrice(BigDecimal.ZERO);
        preorder.setTotalDiscount(BigDecimal.ZERO);
        em.persist(preorder);

        PreorderDetailEntity detail = new PreorderDetailEntity();
        detail.setPreorderEntity(preorder);
        detail.setProductId(productId);
        detail.setShortName(product.getShortName());
        detail.setFullName(product.getFullName());
        detail.setQuantity(5L);
        detail.setPrice(BigDecimal.valueOf(45_000));
        detail.setDiscountAmount(BigDecimal.ZERO);
        detail.setTotalPrice(BigDecimal.valueOf(225_000));
        em.persist(detail);

        nextRequest();
        return preorder.getPreorderId();
    }

    private static CreatePurchasingRequest converting(CreatePurchasingRequest req, Long preorderId) {
        req.setConverting(true);
        req.setPreorderId(preorderId);
        return req;
    }

    private EditProductRequest edit(Tenant tenant, Long productId) {
        EditProductRequest req = new EditProductRequest();
        req.setProductId(productId);
        req.setShortName("TENANT-CHANGED");
        req.setFullName("Tenant test changed");
        req.setSupplierPrice(BigDecimal.valueOf(1));
        req.setSupplierId(tenant.supplier().getSupplierId());
        req.setStock(999L);
        req.setMinimumStock(1L);
        req.setProductPricesDTO(tiers(2));
        return req;
    }

    private Long buy(Tenant tenant, String number, PurchasingDetailDTO... lines) {
        ResponseInBoolean response = pembelianService.createTransaction(request(tenant, number, lines), tenant.account());
        assertTrue(response.isStatus(), response.getMessage());
        nextRequest();
        return em.createQuery("SELECT p.purchasingId FROM PurchasingEntity p WHERE p.purchasingNumber = :number"
                        + " AND p.clientEntity.clientId = :client", Long.class)
                .setParameter("number", number)
                .setParameter("client", tenant.client().getClientId())
                .getSingleResult();
    }

    private CreatePurchasingRequest request(Tenant tenant, String number, PurchasingDetailDTO... lines) {
        CreatePurchasingRequest req = new CreatePurchasingRequest();
        req.setPurchasingNumber(number);
        req.setSupplierId(tenant.supplier().getSupplierId());
        req.setPembelianDetailDTOS(new ArrayList<>(List.of(lines)));
        req.setSubtotal(BigDecimal.ZERO);
        req.setTotalPrice(BigDecimal.ZERO);
        req.setTotalDisc(BigDecimal.ZERO);
        req.setPoDate("2026-12-22");
        req.setCash(true);
        return req;
    }

    private PurchasingDetailDTO line(Long productId) {
        ProductEntity product = em.find(ProductEntity.class, productId);
        PurchasingDetailDTO line = new PurchasingDetailDTO();
        line.setProductId(productId);
        line.setCode(product.getShortName());
        line.setName(product.getFullName());
        line.setQty(2L);
        line.setPrice(BigDecimal.valueOf(60_000));
        line.setDiscAmount(BigDecimal.ZERO);
        line.setTotal(BigDecimal.valueOf(120_000));
        line.setHargaJual1(BigDecimal.valueOf(70_000));
        line.setMarkup1(BigDecimal.TEN);
        return line;
    }

    private static List<ProductPricesDTO> tiers(long price) {
        return new ArrayList<>(List.of(
                new ProductPricesDTO(null, null, BigDecimal.TEN, BigDecimal.valueOf(price), 1L)));
    }

    /** Everything another client could damage: product, price tiers, price history and kartu stok. */
    private List<String> state(Long productId) {
        nextRequest();
        List<String> state = new ArrayList<>();
        ProductEntity product = em.find(ProductEntity.class, productId);
        state.add("product " + product.getShortName() + " " + product.getFullName()
                + " stock=" + product.getStock()
                + " price=" + product.getSupplierPrice().stripTrailingZeros().toPlainString()
                + " deleted=" + (product.getDeletedAt() != null));
        em.createQuery("SELECT p FROM ProductPricesEntity p WHERE p.productEntity.productId = :id"
                        + " ORDER BY p.productPricesId", ProductPricesEntity.class)
                .setParameter("id", productId)
                .getResultList()
                .forEach(p -> state.add("tier " + p.getProductPricesId()
                        + " price=" + p.getPrice().stripTrailingZeros().toPlainString()
                        + " deleted=" + (p.getDeletedAt() != null)));
        state.add("history=" + count("ProductPriceHistoryEntity h WHERE h.productId = :id", productId));
        state.add("kartuStok=" + count("StockMovementsEntity h WHERE h.productEntity.productId = :id", productId));
        nextRequest();
        return state;
    }

    private Long count(String from, Long productId) {
        return em.createQuery("SELECT COUNT(h) FROM " + from, Long.class)
                .setParameter("id", productId)
                .getSingleResult();
    }

    private boolean isRollbackOnly() {
        EntityManagerHolder holder =
                (EntityManagerHolder) TransactionSynchronizationManager.getResource(entityManagerFactory);
        return holder.getEntityManager().getTransaction().getRollbackOnly();
    }

    /** Each service call is its own request in production: flush and forget what was loaded. */
    private void nextRequest() {
        em.flush();
        em.clear();
    }
}
