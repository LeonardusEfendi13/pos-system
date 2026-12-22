package com.pos.posApps.Service;

import com.pos.posApps.DTO.Dtos.*;
import com.pos.posApps.DTO.Enum.EnumRole.TipeKartuStok;
import com.pos.posApps.Entity.*;
import com.pos.posApps.Repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

import static com.pos.posApps.Util.Generator.getCurrentTimestamp;

@Service
public class ProductService {
    @Autowired
    ProductRepository productRepository;

    @Autowired
    SupplierRepository supplierRepository;

    @Autowired
    ProductPricesRepository productPricesRepository;

    @Autowired
    StockMovementsRepository stockMovementsRepository;

    @Autowired
    StockMovementService stockMovementService;

    @Autowired
    PriceListService priceListService;

    @Autowired
    CompatibleProductsRepository compatibleProductsRepository;

    @Autowired
    VehicleRepository vehicleRepository;

    @Autowired
    CategoryRepository categoryRepository;

    @Autowired
    ProductSetRepository productSetRepository;

    @Autowired
    ProductPriceHistoryService productPriceHistoryService;

    private ProductDTO convertToDTO(ProductEntity product) {
        CategoryEntity category = product.getCategoryEntity();
        CategoryEntity parent = category == null ? null : category.getParent();
        return new ProductDTO(
                product.getProductId(),
                product.getShortName(),
                product.getFullName(),
                product.getSupplierPrice(),
                product.getStock(),
                product.getProductPricesEntity() == null
                        ? new ArrayList<>()
                        : product.getProductPricesEntity().stream()
                        .map(productPrices -> new ProductPricesDTO(
                                productPrices.getProductPricesId(),
                                product.getProductId(),
                                productPrices.getPercentage(),
                                productPrices.getPrice(),
                                productPrices.getMaximalCount()
                        ))
                        .collect(Collectors.toList()),
                product.getSupplierEntity().getSupplierId(),
                product.getMinimumStock(),
                product.getCompatibleProductsEntities() == null ? new ArrayList<>() :
                        product.getCompatibleProductsEntities().stream()
                                .map(cp ->
                                        new CompatibleProductsDTO(
                                                cp.getProductEntity().getProductId(),
                                                cp.getVehicleEntity() != null ? cp.getVehicleEntity().getId() : null,
                                                cp.getYearStart(),
                                                cp.getYearEnd(),
                                                cp.getVehicleEntity() != null ? cp.getVehicleEntity().getModel() : null
                                        ))
                                .collect(Collectors.toList()),
                category == null ? null : category.getCategoryId(),
                category == null ? null : category.getName(),
                parent == null ? null : parent.getCategoryId(),
                false,
                null
        );
    }

    private ResponseInBoolean applyCategory(ProductEntity product, Long categoryId, Long clientId) {
        // Null means the field was omitted (kasir add/edit). Do not clear an existing category.
        if (categoryId == null) {
            return null;
        }

        Optional<CategoryEntity> categoryOpt = categoryRepository
                .findFirstByCategoryIdAndClientEntity_ClientIdAndDeletedAtIsNull(categoryId, clientId);
        if (categoryOpt.isEmpty()) {
            return new ResponseInBoolean(false, "Kategori tidak ditemukan");
        }

        product.setCategoryEntity(categoryOpt.get());
        return null;
    }

    public ProductDTO findProductById(Long productId) {
        Optional<ProductEntity> dataOpt = productRepository.findFirstByProductIdAndDeletedAtIsNull(productId);
        if (dataOpt.isEmpty()) {
            return new ProductDTO();
        }
        ProductEntity productEntity = dataOpt.get();
        return convertToDTO(productEntity);
    }

    public List<StockMovementsDTO> getStockMovementData(Long clientId, Long productId, LocalDateTime startDate, LocalDateTime endDate) {
        List<StockMovementsEntity> stockMovementData = stockMovementsRepository
                .findAllByClientEntity_ClientIdAndProductEntity_ProductIdAndCreatedAtBetweenAndDeletedAtIsNullOrderByStockMovementsIdAsc(
                        clientId, productId, startDate, endDate);
        return stockMovementData.stream().map(data -> new StockMovementsDTO(
                data.getStockMovementsId(),
                data.getReferenceNo(),
                data.getTipeKartuStok(),
                data.getQtyIn(),
                data.getQtyOut(),
                data.getSaldo(),
                data.getCreatedAt(),
                data.getInvDate()
        )).collect(Collectors.toList());
    }


    public List<StockMovementsDTO> getStockMovements(
            Long clientId,
            Long productId,
            LocalDateTime startDate,
            LocalDateTime endDate) {
        return stockMovementsRepository.findKartuStok(
                clientId,
                productId,
                startDate,
                endDate
        );
    }

    public KartuStokTotals summarizeKartuStok(
            Long clientId,
            Long productId,
            LocalDateTime startDate,
            LocalDateTime endDate) {
        List<Object[]> rows = stockMovementsRepository.summarizeKartuStok(
                clientId,
                productId,
                startDate,
                endDate,
                String.valueOf(TipeKartuStok.PRETEL.ordinal()),
                String.valueOf(TipeKartuStok.KOREKSI_PRETEL.ordinal())
        );
        if (rows.isEmpty() || rows.get(0) == null || rows.get(0).length < 3) {
            return new KartuStokTotals(0L, 0L, 0L);
        }
        Object[] row = rows.get(0);
        return new KartuStokTotals(toLong(row[0]), toLong(row[1]), toLong(row[2]));
    }

    public Long getSaldoAkhir(
            Long clientId,
            Long productId,
            LocalDateTime startDate,
            LocalDateTime endDate,
            Long stockAwal) {
        List<Long> saldo = stockMovementsRepository.findLastSaldoInRange(
                clientId,
                productId,
                startDate,
                endDate,
                PageRequest.of(0, 1)
        );
        if (saldo.isEmpty() || saldo.get(0) == null) {
            return stockAwal == null ? 0L : stockAwal;
        }
        return saldo.get(0);
    }

    public Long getStockAwalProduct(Long productId, LocalDateTime startDate) {
        List<Long> saldo = stockMovementsRepository.findOpeningSaldo(
                productId,
                startDate,
                PageRequest.of(0, 1)
        );
        if (saldo.isEmpty() || saldo.get(0) == null) {
            return 0L;
        }
        return saldo.get(0);
    }

    private static long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return 0L;
    }

    //For master product
    public Page<ProductDTO> getProductData(Long clientId, Pageable pageable, Long supplierId, Boolean isPurchasing, Boolean isMasterProduct) {
        return getProductData(clientId, pageable, supplierId, isPurchasing, isMasterProduct, null);
    }

    public Page<ProductDTO> getProductData(Long clientId, Pageable pageable, Long supplierId, Boolean isPurchasing, Boolean isMasterProduct, Long categoryId) {
        Page<ProductEntity> productData = productRepository.findAllWithPricesByClientId(clientId, pageable, supplierId, categoryId);
        return markPage(clientId, productData.map(this::convertToDTO));
    }

    //for non master products
    public Page<ProductDTO> getProductData(Long clientId, Pageable pageable, Long supplierId, Boolean isPurchasing) {
        Page<ProductEntity> productData = productRepository.findAllWithPricesByClientId(clientId, pageable, supplierId, null);
        if (!Boolean.TRUE.equals(isPurchasing)) {
            return markPage(clientId, productData.map(this::convertToDTO));
        }
        // Price list lookups are only needed to suggest a purchase price
        Map<Long, BigDecimal> storedPrices = new HashMap<>();
        productData.getContent().forEach(product -> {
            storedPrices.put(product.getProductId(), product.getSupplierPrice());
            SuggestedPricesDTO priceDto = priceListService.getSuggestedPriceByPartNumber(product.getShortName());
            String supplierPriceStr = priceDto.getBasicPrice();
            if (supplierPriceStr != null && !supplierPriceStr.isBlank() && isPurchasing) {
                product.setSupplierPrice(new BigDecimal(supplierPriceStr));
            }
        });
        return markPage(clientId, productData.map(product -> {
            ProductDTO dto = convertToDTO(product);
            dto.setHargaBeliLama(storedPrices.get(product.getProductId()));
            return dto;
        }));
    }

    public Page<ProductDTO> searchProductData(Long clientId, String search, Pageable pageable, Long supplierIdFilter) {
        return searchProductData(clientId, search, pageable, supplierIdFilter, null);
    }

    public Page<ProductDTO> searchProductData(Long clientId, String search, Pageable pageable, Long supplierIdFilter, Long categoryId) {
        String trimmedSearch = (search != null) ? search.trim() : "";

        if (trimmedSearch.isEmpty()) {
            return getProductData(clientId, pageable, supplierIdFilter, false, true, categoryId);
        }

        Page<ProductEntity> productData = productRepository
                .searchProducts(
                        clientId,
                        trimmedSearch,
                        pageable,
                        supplierIdFilter,
                        categoryId
                );

        return markPage(clientId, productData.map(this::convertToDTO));
    }

    @Transactional
    public ResponseInBoolean insertProducts(CreateProductRequest req, ClientEntity clientData) {
        try {
            req.setFullName(req.getFullName().trim());
            req.setShortName(req.getShortName().trim());
            ProductEntity productEntity = productRepository.findFirstActiveProduct(req.getFullName(), req.getShortName(), req.getProductId(), clientData.getClientId());
            if (productEntity != null) {
                return new ResponseInBoolean(false, "Barang sudah ada");
            }

            Optional<SupplierEntity> supplierEntityOpt = supplierRepository.findFirstBySupplierIdAndDeletedAtIsNullAndClientEntity_ClientId(req.getSupplierId(), clientData.getClientId());
            if (supplierEntityOpt.isEmpty()) {
                return new ResponseInBoolean(false, "Data Supplier tidak ditemukan");
            }

            SupplierEntity supplierEntity = supplierEntityOpt.get();

            //Insert Product
            ProductEntity newProduct = new ProductEntity();
            newProduct.setShortName(req.getShortName());
            newProduct.setFullName(req.getFullName());
            newProduct.setSupplierPrice(req.getSupplierPrice());
            newProduct.setSupplierEntity(supplierEntity);
            newProduct.setStock(req.getStock() != null ? req.getStock() : 0L);
            newProduct.setMinimumStock(req.getMinimumStock());
            newProduct.setClientEntity(clientData);
            ResponseInBoolean categoryResult = applyCategory(newProduct, req.getCategoryId(), clientData.getClientId());
            if (categoryResult != null) {
                return categoryResult;
            }
            productRepository.save(newProduct);

            //Start insert compatible Product
            if (req.getCompatibleVehicles() != null && !req.getCompatibleVehicles().isEmpty()) {
                for (CompatibleProductsDTO c : req.getCompatibleVehicles()) {
                    CompatibleProductsEntity compatibleProducts = new CompatibleProductsEntity();
                    VehicleEntity v = vehicleRepository.findFirstById(c.getVehicleId());
                    compatibleProducts.setVehicleEntity(v);
                    compatibleProducts.setProductEntity(newProduct);
                    compatibleProducts.setYearStart(c.getYearStart());
                    compatibleProducts.setYearEnd(c.getYearEnd());
                    compatibleProductsRepository.save(compatibleProducts);
                }
            }

            stockMovementService.insertKartuStok(new AdjustStockDTO(
                    newProduct,
                    "-",
                    TipeKartuStok.PENYESUAIAN,
                    0L,
                    0L,
                    req.getStock(),
                    clientData,
                    getCurrentTimestamp()
            ));

            for (ProductPricesDTO productPricesData : req.getProductPricesDTO()) {
                ProductPricesEntity newProductPrices = new ProductPricesEntity();
                newProductPrices.setProductEntity(newProduct);
                newProductPrices.setPrice(productPricesData.getPrice());
                newProductPrices.setMaximalCount(productPricesData.getMaximalCount());
                newProductPrices.setPercentage(productPricesData.getPercentage());
                productPricesRepository.save(newProductPrices);
            }
            productPriceHistoryService.recordManual(newProduct);
            return new ResponseInBoolean(true, "Berhasil tambah produk baru");
        } catch (Exception e) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            System.out.println("Exception : " + e.getMessage());
            return new ResponseInBoolean(false, "Gagal insert produk, hubungi admin!");
        }

    }

    @Transactional
    public ResponseInBoolean editProducts(EditProductRequest req, ClientEntity clientEntity) {
        try {
            // Another client's product is reported as not found, so its id is not confirmed
            Optional<ProductEntity> productEntityOpt = productRepository
                    .findFirstByProductIdAndClientEntity_ClientIdAndDeletedAtIsNull(req.getProductId(), clientEntity.getClientId());
            if (productEntityOpt.isEmpty()) {
                return new ResponseInBoolean(false, "Data barang belum ketemu");
            }

            ProductEntity productEntity = productEntityOpt.get();

            boolean isDuplicate =
                    productRepository.existsByFullNameAndClientEntity_ClientIdAndDeletedAtIsNullAndProductIdNot(req.getFullName(), clientEntity.getClientId(), req.getProductId())
                            || productRepository.existsByShortNameAndClientEntity_ClientIdAndDeletedAtIsNullAndProductIdNot(req.getShortName(), clientEntity.getClientId(), req.getProductId())
                            || productRepository.existsByProductIdAndClientEntity_ClientIdAndDeletedAtIsNullAndProductIdNot(req.getProductId(), clientEntity.getClientId(), req.getProductId());
            if (isDuplicate) {
                return new ResponseInBoolean(false, "Kode barang sudah ada");
            }

            if (!Objects.equals(req.getStock(), productEntity.getStock())) {
                stockMovementService.insertKartuStok(new AdjustStockDTO(
                        productEntity,
                        "-",
                        TipeKartuStok.PENYESUAIAN,
                        0L,
                        0L,
                        req.getStock(),
                        clientEntity,
                        getCurrentTimestamp()
                ));
            }

            Optional<SupplierEntity> supplierEntityOpt = supplierRepository.findFirstBySupplierIdAndDeletedAtIsNullAndClientEntity_ClientId(req.getSupplierId(), clientEntity.getClientId());
            if (supplierEntityOpt.isEmpty()) {
                // The kartu stok row above is already written
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                return new ResponseInBoolean(false, "Data supplier tidak ditemukan");
            }
            SupplierEntity supplierEntity = supplierEntityOpt.get();

            ProductPriceHistoryEntity pricesBefore = productPriceHistoryService.snapshot(productEntity);

            productEntity.setShortName(req.getShortName());
            productEntity.setFullName(req.getFullName());
            productEntity.setSupplierPrice(req.getSupplierPrice());
            productEntity.setSupplierEntity(supplierEntity);
            productEntity.setStock(req.getStock() != null ? req.getStock() : 0L);
            productEntity.setMinimumStock(req.getMinimumStock());
            ResponseInBoolean categoryResult = applyCategory(productEntity, req.getCategoryId(), clientEntity.getClientId());
            if (categoryResult != null) {
                // The entity is already modified; without this the new price commits with no history row
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                return categoryResult;
            }
            productRepository.save(productEntity);

            //Delete all product prices related to product id
            productPricesRepository.deleteAllByProductEntity_ProductId(req.getProductId());

            //Delete all compatible vehicle related to product id
            compatibleProductsRepository.deleteAllByProductEntity_ProductId(req.getProductId());

            if (req.getCompatibleVehicles() != null) {
                req.setCompatibleVehicles(
                        req.getCompatibleVehicles()
                                .stream()
                                .filter(Objects::nonNull)
                                .filter(v -> v.getVehicleId() != null)
                                .toList()
                );
                for (CompatibleProductsDTO cp : req.getCompatibleVehicles()) {
                    CompatibleProductsEntity newCompatibleProduct = new CompatibleProductsEntity();
                    VehicleEntity vehicleData = vehicleRepository.findFirstById(cp.getVehicleId());
                    newCompatibleProduct.setProductEntity(productEntity);
                    newCompatibleProduct.setVehicleEntity(vehicleData);
                    newCompatibleProduct.setYearStart(cp.getYearStart());
                    newCompatibleProduct.setYearEnd(cp.getYearEnd());
                    compatibleProductsRepository.save(newCompatibleProduct);
                }
            }


            for (ProductPricesDTO productPricesData : req.getProductPricesDTO()) {
                ProductPricesEntity newProductPrices = new ProductPricesEntity();
                newProductPrices.setProductEntity(productEntity);
                newProductPrices.setPrice(productPricesData.getPrice());
                newProductPrices.setMaximalCount(productPricesData.getMaximalCount());
                newProductPrices.setPercentage(productPricesData.getPercentage());
                productPricesRepository.save(newProductPrices);
            }
            productPriceHistoryService.recordManualIfChanged(productEntity, pricesBefore);
            return new ResponseInBoolean(true, "Berhasil Edit Data");
        } catch (Exception e) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return new ResponseInBoolean(false, e.getMessage());
        }
    }

    @Transactional
    public boolean deleteProducts(Long productId, Long clientId) {
        Optional<ProductEntity> productEntityOpt = productRepository
                .findFirstByProductIdAndClientEntity_ClientIdAndDeletedAtIsNull(productId, clientId);
        if (productEntityOpt.isEmpty()) {
            return false;
        }
        ProductEntity productEntity = productEntityOpt.get();
        productEntity.setDeletedAt(getCurrentTimestamp());
        productRepository.save(productEntity);

        List<ProductPricesEntity> productPricesEntity = productPricesRepository.findAllByProductEntity_ProductIdOrderByProductPricesIdDesc(productId);

        for (ProductPricesEntity data : productPricesEntity) {
            data.setDeletedAt(getCurrentTimestamp());
            productPricesRepository.save(data);
        }

        return true;
    }

    public SearchContextDTO parseKeyword(String input) {
        String normalized = input.toLowerCase().trim();
        List<String> tokens = new ArrayList<>(List.of(normalized.split("\\s+")));

        List<VehicleEntity> matchedVehicles = new ArrayList<>();

        String baseToken = null;

        for (String t : tokens) {
            if (t.isBlank()) continue;
            if (!isVehicleCandidate(t)) continue;

            boolean exists = vehicleRepository.existsByModelContainingIgnoreCase(t);
            if (exists) {
                baseToken = t;
                break;
            }
        }

        // Kalau tidak ada vehicle sama sekali
        if (baseToken == null) {
            SearchContextDTO ctx = new SearchContextDTO();
            ctx.setRawKeyword(normalized);
            ctx.setProductKeyword(normalized);
            ctx.setVehicles(List.of());
            return ctx;
        }

        List<VehicleEntity> baseVehicles =
                vehicleRepository.findByModelContainingIgnoreCase(baseToken);

        String finalBaseToken = baseToken;

        List<String> variantTokens = tokens.stream()
                .filter(t -> !t.equals(finalBaseToken))
                .filter(t -> !t.isBlank())
                // hanya token yg memang prefix dari model vehicle
                .filter(t ->
                        baseVehicles.stream().anyMatch(v ->
                                Arrays.stream(v.getModel().toLowerCase().split("\\s+"))
                                        .anyMatch(mt -> mt.startsWith(t))
                        )
                )
                .toList();

        if (!variantTokens.isEmpty()) {
            // user menyebut variant → FILTER KETAT
            for (VehicleEntity v : baseVehicles) {
                String model = v.getModel().toLowerCase();

                boolean allVariantMatch = variantTokens.stream()
                        .allMatch(t ->
                                Arrays.stream(model.split("\\s+"))
                                        .anyMatch(mt -> mt.startsWith(t))
                        );

                if (allVariantMatch) {
                    matchedVehicles.add(v);
                }
            }
        } else {
            // hanya base vehicle → ambil semua variannya
            matchedVehicles.addAll(baseVehicles);
        }

        List<String> productTokens = new ArrayList<>(tokens);

        String finalBaseToken1 = baseToken;
        productTokens.removeIf(t ->
                t.equals(finalBaseToken1) || variantTokens.contains(t)
        );

        SearchContextDTO ctx = new SearchContextDTO();
        ctx.setVehicles(matchedVehicles);
        ctx.setRawKeyword(normalized);
        ctx.setProductKeyword(String.join(" ", productTokens).trim());

        return ctx;
    }

    boolean isVehicleCandidate(String t) {
        return
                t.length() >= 2 &&
                        t.matches(".*[a-zA-Z].*"); // must contain letters
    }

    public List<ProductDTO> searchProductByKeyword(
            Long clientId,
            String keyword,
            String field
    ) {

        SearchContextDTO ctx = parseKeyword(keyword);
        Set<ProductEntity> result = new LinkedHashSet<>();

        // 🅰️ Product name search
        result.addAll(
                productRepository.searchByProductName(
                        ctx.getRawKeyword(),
                        field
                )
        );

        // 🅱️ Compatibility + product filter
        if (!ctx.getVehicles().isEmpty()
                && ctx.getProductKeyword() != null
                && !ctx.getProductKeyword().isBlank()) {

            for (VehicleEntity v : ctx.getVehicles()) {
                result.addAll(
                        productRepository.searchByVehicleAndProductKeyword(
                                v.getModel(),
                                ctx.getProductKeyword(),
                                field
                        )
                );
            }
        }

        return markProductSets(clientId, result.stream()
                .map(this::convertToDTO)
                .toList());
    }

    public List<ProductEntity> fallbackSearch(Long clientId, String keyword, String field) {
        if ("shortName".equalsIgnoreCase(field)) {
            return productRepository.findByShortNameContaining(clientId, keyword);
        } else if ("fullName".equalsIgnoreCase(field)) {
            return productRepository.findByFullNameContaining(clientId, keyword);
        } else {
            return productRepository.findAllWithPricesByClientId(clientId, keyword);
        }
    }

    public ProductDTO findProductByCode(Long clientId, String keyword, Boolean isPurchasing) {
        ProductEntity productData = productRepository.findByShortNameAndClientEntity_ClientIdAndDeletedAtIsNull(keyword, clientId);
        String code = productData.getShortName();
        BigDecimal storedPrice = productData.getSupplierPrice();
        String supplierPrice = priceListService.getSuggestedPriceByPartNumber(code).getBasicPrice();
        if (supplierPrice != null && !supplierPrice.isBlank() && isPurchasing) {
            productData.setSupplierPrice(new BigDecimal(supplierPrice));
        }
        ProductDTO dto = convertToDTO(productData);
        dto.setHargaBeliLama(storedPrice);
        return markProductSets(clientId, List.of(dto)).get(0);
    }

    private Page<ProductDTO> markPage(Long clientId, Page<ProductDTO> page) {
        markProductSets(clientId, page.getContent());
        return page;
    }

    private List<ProductDTO> markProductSets(Long clientId, List<ProductDTO> rows) {
        if (rows == null || rows.isEmpty() || clientId == null) {
            return rows;
        }

        Set<Long> parents = new HashSet<>(productSetRepository.findActiveParentProductIds(clientId));
        for (ProductDTO row : rows) {
            row.setHasProductSet(row.getProductId() != null && parents.contains(row.getProductId()));
        }
        return rows;
    }

    public List<ProductDTO> getUnderstockProductData(Long clientId, Long supplierId) {
        List<ProductEntity> productData = productRepository.getUnderstockProductData(clientId, supplierId);
        return productData.stream().map(this::convertToDTO).collect(Collectors.toList());
    }
}
