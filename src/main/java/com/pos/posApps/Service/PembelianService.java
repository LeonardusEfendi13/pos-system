package com.pos.posApps.Service;

import com.pos.posApps.DTO.Dtos.*;
import com.pos.posApps.DTO.Enum.EnumRole.TipeKartuStok;
import com.pos.posApps.Entity.*;
import com.pos.posApps.Repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.pos.posApps.Util.Generator.getCurrentTimestamp;

@Service
public class PembelianService {
    @Autowired
    PurchasingDetailRepository purchasingDetailRepository;

    @Autowired
    PurchasingRepository purchasingRepository;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    SupplierRepository supplierRepository;

    @Autowired
    StockMovementService stockMovementService;

    @Autowired
    ProductPricesRepository productPricesRepository;

    @Autowired
    BuktiBayarRepository buktiBayarRepository;

    @Autowired
    PreorderService preorderService;

    @Autowired
    ProductPriceHistoryService productPriceHistoryService;

    public Page<PembelianDTO> getPembelianData(
            AccountEntity accountData,
            LocalDateTime startDate,
            LocalDateTime endDate,
            Long supplierId,
            Boolean lunas,
            Boolean tunai,
            Pageable pageable) {
        Long clientId = accountData.getClientEntity().getClientId();

        Page<PurchasingEntity> purchasingData = purchasingRepository.findPurchasingData(
                clientId, supplierId, lunas, tunai, startDate, endDate, pageable
        );

        return purchasingData.map(this::convertToDTO);
    }

    public BigDecimal getTotalPurchasing(
            Long clientId,
            Long supplierId,
            Boolean lunas,
            Boolean tunai,
            LocalDateTime startDate,
            LocalDateTime endDate,
            String search
    ) {
        String trimmedSearch = search == null ? "" : search.trim();
        return purchasingRepository.sumPurchasingData(
                clientId,
                supplierId,
                lunas,
                tunai,
                startDate,
                endDate,
                trimmedSearch
        );
    }

    public Page<PembelianDTO> searchPembelianData(AccountEntity accountData, LocalDateTime startDate, LocalDateTime endDate, Long supplierId, Boolean lunas, Boolean tunai, String search, Pageable pageable) {
        String trimmedSearch = (search != null) ? search.trim() : "";
        Long clientId = accountData.getClientEntity().getClientId();
        if (trimmedSearch.isEmpty()) {
            return getPembelianData(accountData, startDate, endDate, supplierId, lunas, tunai, pageable);
        }

        Page<PurchasingEntity> purchasingData = purchasingRepository
                .searchPurchasings(
                        clientId,
                        startDate,
                        endDate,
                        supplierId,
                        lunas,
                        tunai,
                        trimmedSearch,
                        pageable
                );

        return purchasingData.map(this::convertToDTO);
    }

    private PembelianDTO convertToDTO(PurchasingEntity purchasings) {
        String name = "Unknown";
        if(purchasings.getAccountEntity() != null) {
            if (purchasings.getAccountEntity().getName() != null && !purchasings.getAccountEntity().getName().isBlank()) {
                name = purchasings.getAccountEntity().getName();
            }
        }
        return new PembelianDTO(
                purchasings.getPurchasingId(),
                purchasings.getPurchasingNumber(),
                purchasings.getPoDate(),
                purchasings.isCash(),
                purchasings.getPoDueDate(),
                purchasings.getTotalPrice(),
                purchasings.getTotalDiscount(),
                new SupplierDTO(
                        purchasings.getSupplierEntity().getSupplierId(),
                        purchasings.getSupplierEntity().getSupplierName()
                ),
                purchasings.isPaid(),
                purchasings.getSubtotal(),
                purchasings.getPurchasingDetailEntities().stream()
                        .map(purchasingDetail -> new PembelianDetailDTO(
                                purchasingDetail.getPurchasingDetailId(),
                                purchasingDetail.getShortName(),
                                purchasingDetail.getFullName(),
                                purchasingDetail.getQty(),
                                purchasingDetail.getPrice(),
                                purchasingDetail.getDiscAmount(),
                                purchasingDetail.getTotalPrice(),
                                purchasingDetail.getMarkup1(),
                                purchasingDetail.getMarkup2(),
                                purchasingDetail.getMarkup3(),
                                purchasingDetail.getHargaJual1(),
                                purchasingDetail.getHargaJual2(),
                                purchasingDetail.getHargaJual3(),
                                purchasingDetail.getProductId()
                        ))
                        .collect(Collectors.toList()),
                name
        );
    }

    public boolean checkNoFaktur(String noFaktur, ClientEntity clientData, Long supplierId) {
        Optional<PurchasingEntity> purchasingsOpt = purchasingRepository.findFirstByClientEntity_ClientIdAndPurchasingNumberAndSupplierEntity_SupplierId(clientData.getClientId(), noFaktur, supplierId);
        return purchasingsOpt.isEmpty();
    }

    public PembelianDTO getPembelianDataById(Long clientId, Long pembelianId) {
        Optional<PurchasingEntity> purchasingsOpt = purchasingRepository.findFirstByClientEntity_ClientIdAndPurchasingIdAndPurchasingDetailEntitiesIsNotNullAndDeletedAtIsNull(clientId, pembelianId);
        if (purchasingsOpt.isEmpty()) {
            return null;
        }
        PurchasingEntity purchasings = purchasingsOpt.get();
        return new PembelianDTO(
                purchasings.getPurchasingId(),
                purchasings.getPurchasingNumber(),
                purchasings.getPoDate(),
                purchasings.isCash(),
                purchasings.getPoDueDate(),
                purchasings.getTotalPrice(),
                purchasings.getTotalDiscount(),
                new SupplierDTO(
                        purchasings.getSupplierEntity().getSupplierId(),
                        purchasings.getSupplierEntity().getSupplierName()
                ),
                purchasings.isPaid(),
                purchasings.getSubtotal(),
                purchasings.getPurchasingDetailEntities().stream()
                        .map(purchasingDetail -> new PembelianDetailDTO(
                                purchasingDetail.getPurchasingDetailId(),
                                purchasingDetail.getShortName(),
                                purchasingDetail.getFullName(),
                                purchasingDetail.getQty(),
                                purchasingDetail.getPrice(),
                                purchasingDetail.getDiscAmount(),
                                purchasingDetail.getTotalPrice(),
                                purchasingDetail.getMarkup1(),
                                purchasingDetail.getMarkup2(),
                                purchasingDetail.getMarkup3(),
                                purchasingDetail.getHargaJual1(),
                                purchasingDetail.getHargaJual2(),
                                purchasingDetail.getHargaJual3(),
                                purchasingDetail.getProductId()
                        ))
                        .collect(Collectors.toList()),
                purchasings.getAccountEntity().getName()
        );
    }

    @Transactional
    public boolean deletePurchasing(Long purchasingId, ClientEntity clientData) {
        Optional<PurchasingEntity> transactionEntityOpt = purchasingRepository.findFirstByClientEntity_ClientIdAndPurchasingIdAndPurchasingDetailEntitiesIsNotNullAndDeletedAtIsNull(clientData.getClientId(), purchasingId);
        if (transactionEntityOpt.isEmpty()) {
            return false;
        }
        PurchasingEntity transactionEntity = transactionEntityOpt.get();

        //Restore stock from old purchasing detail
        List<PurchasingDetailEntity> oldTransactions = purchasingDetailRepository.findAllByPurchasingEntity_PurchasingIdOrderByPurchasingDetailIdDesc(purchasingId);
        for (PurchasingDetailEntity old : oldTransactions) {
            // By id, so a renamed product is still found; details without an id fall back to the names
            ProductEntity product = old.getProductId() == null
                    ? productRepository.findAndLockProduct(old.getFullName(), old.getShortName(), clientData.getClientId())
                    : productRepository.findAndLockByProductId(old.getProductId(), clientData.getClientId()).orElse(null);

            if (product != null) {
                Long restoredStock = product.getStock() - old.getQty();
                product.setStock(restoredStock);
                productRepository.save(product);

                stockMovementService.insertKartuStok(new AdjustStockDTO(
                        product,
                        transactionEntity.getPurchasingNumber(),
                        TipeKartuStok.KOREKSI_PEMBELIAN,
                        0L,
                        old.getQty(),
                        restoredStock,
                        clientData,
                        getCurrentTimestamp()
                ));
            }
            old.setDeletedAt(getCurrentTimestamp());
            purchasingDetailRepository.save(old);
        }

        transactionEntity.setDeletedAt(getCurrentTimestamp());
        purchasingRepository.save(transactionEntity);

        productPriceHistoryService.syncActivePrice(productPriceHistoryService.voidByPurchasing(purchasingId));

        return true;
    }

    @Transactional
    public ResponseInBoolean createTransaction(CreatePurchasingRequest req, AccountEntity accountData) {
        String lastProduct = "Tanya Leon";
        ClientEntity clientData = accountData.getClientEntity();

        //Update data preorder kalau memang converting
        if(req.isConverting()){
            //Ambil code dan full name, cocokan, liat qty dari req.. pokoknya nanti qty_preorder - qty_req.. Kalau hasilnya <= 0, remove dari preorder.
            Boolean isPreorderUpdated = preorderService.updatePreorderByConvertedData(req.getPembelianDetailDTOS(), req.getPreorderId(), accountData.getClientEntity().getClientId());
            if(!isPreorderUpdated){
                return new ResponseInBoolean(false, "Gagal update data preorder");
            }
        }
        //Cek no faktur
        Optional<PurchasingEntity> pembelian = purchasingRepository.findFirstByPurchasingNumberAndClientEntity_ClientIdAndDeletedAtIsNull(req.getPurchasingNumber(), clientData.getClientId());
        if (pembelian.isPresent()) {
            return new ResponseInBoolean(false, "Nomor Faktur Sudah Ada");
        }
        try {
            //Get Supplier Entity
            Optional<SupplierEntity> supplierEntity = supplierRepository.findFirstBySupplierIdAndDeletedAtIsNullAndClientEntity_ClientId(req.getSupplierId(), clientData.getClientId());
            if (supplierEntity.isEmpty()) {
                return new ResponseInBoolean(false, "Supplier Tidak ada");
            }
            //insert the transaction data
            PurchasingEntity purchasingEntity = new PurchasingEntity();
            purchasingEntity.setPurchasingNumber(req.getPurchasingNumber());
            purchasingEntity.setSupplierEntity(supplierEntity.get());
            purchasingEntity.setTotalPrice(req.getTotalPrice());
            purchasingEntity.setTotalDiscount(req.getTotalDisc());
            purchasingEntity.setPoDate(LocalDate.parse(req.getPoDate()).atStartOfDay());
            if (!req.isCash()) {
                purchasingEntity.setPoDueDate(LocalDate.parse(req.getPoDueDate()).atStartOfDay());
            }
            purchasingEntity.setCash(req.isCash());
            //Assign isPaid with isCash
            purchasingEntity.setPaid(req.isCash());
            purchasingEntity.setClientEntity(clientData);
            purchasingEntity.setSubtotal(req.getSubtotal());
            purchasingEntity.setAccountEntity(accountData);
            purchasingRepository.save(purchasingEntity);

            for (PurchasingDetailDTO dtos : req.getPembelianDetailDTOS()) {
                //Get product Entity
                Optional<ProductEntity> productEntityOpt = productRepository.findFirstByProductIdAndDeletedAtIsNull(dtos.getProductId());
                if(productEntityOpt.isEmpty()){
                    TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                    return new ResponseInBoolean(false, "Produk " + dtos.getName() + " tidak ditemukan");
                }
                ProductEntity productEntity = productEntityOpt.get();
//                ProductEntity productEntity = productRepository.findAndLockProduct(dtos.getName(), dtos.getCode(), clientData.getClientId());

                PurchasingDetailEntity purchasingDetailEntity = new PurchasingDetailEntity();
                lastProduct = dtos.getCode();
                purchasingDetailEntity.setProductId(dtos.getProductId());
                purchasingDetailEntity.setShortName(productEntity.getShortName());
                purchasingDetailEntity.setFullName(productEntity.getFullName());
                purchasingDetailEntity.setQty(dtos.getQty());
                purchasingDetailEntity.setPrice(dtos.getPrice());
                purchasingDetailEntity.setDiscAmount(dtos.getDiscAmount());
                purchasingDetailEntity.setTotalPrice(dtos.getTotal());
                purchasingDetailEntity.setPurchasingEntity(purchasingEntity);

                int counter = 0;
                for (ProductPricesEntity productPriceData : productEntity.getProductPricesEntity()) {
                    counter++;
                    if (productPriceData.getPrice() != null && productPriceData.getPrice().compareTo(BigDecimal.ZERO) > 0) {
                        if (counter == 1) {
                            purchasingDetailEntity.setMarkup1(dtos.getMarkup1());
                            purchasingDetailEntity.setHargaJual1(dtos.getHargaJual1());
                        } else if (counter == 2) {
                            purchasingDetailEntity.setMarkup2(dtos.getMarkup2());
                            purchasingDetailEntity.setHargaJual2(dtos.getHargaJual2());
                        } else if (counter == 3) {
                            purchasingDetailEntity.setMarkup3(dtos.getMarkup3());
                            purchasingDetailEntity.setHargaJual3(dtos.getHargaJual3());
                        }
                    }
                }
                purchasingDetailRepository.save(purchasingDetailEntity);
                //Update product stock
                Long newStock = productEntity.getStock() + dtos.getQty();
                productEntity.setSupplierPrice(dtos.getPrice());
                productEntity.setStock(newStock);
                productRepository.save(productEntity);

                //Update Product Prices
                List<ProductPricesEntity> productPricesList = productPricesRepository.findAllByProductEntity_ProductIdOrderByProductPricesIdAsc(productEntity.getProductId());
                int index = 0;
                for (ProductPricesEntity data : productPricesList) {
                    if (index == 0 && dtos.getHargaJual1() != null) {
                        data.setPrice(dtos.getHargaJual1());
                        data.setPercentage(dtos.getMarkup1());
                    } else if (index == 1 && dtos.getHargaJual2() != null) {
                        data.setPrice(dtos.getHargaJual2());
                        data.setPercentage(dtos.getMarkup2());
                    } else if (index == 2 && dtos.getHargaJual3() != null) {
                        data.setPrice(dtos.getHargaJual3());
                        data.setPercentage(dtos.getMarkup3());
                    }
                    productPricesRepository.save(data);
                    index++;
                }
                productPriceHistoryService.recordPurchase(productEntity, purchasingEntity.getPurchasingId());

                //Insert kartu stok
                stockMovementService.insertKartuStok(new AdjustStockDTO(
                        productEntity,
                        req.getPurchasingNumber(),
                        TipeKartuStok.PEMBELIAN,
                        dtos.getQty(),
                        0L,
                        newStock,
                        clientData,
                        LocalDate.parse(req.getPoDate()).atStartOfDay()
                ));
            }
            return new ResponseInBoolean(true, "Berhasil simpan data");
        } catch (Exception e) {
            e.printStackTrace();
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return new ResponseInBoolean(false, e.getMessage() + ". Error karena : " + lastProduct);
        }
    }

    @Transactional
    public ResponseInBoolean editTransaction(
            Long purchasingId,
            CreatePurchasingRequest req,
            AccountEntity accountData
    ) {

        String lastProduct = "-";
        ClientEntity clientData = accountData.getClientEntity();

        System.out.println("Request : " + req);

        try {

            // =====================================================
            // DUPLICATE CHECK
            // =====================================================
            if (purchasingRepository
                    .existsByPurchasingNumberAndClientEntity_ClientIdAndDeletedAtIsNullAndPurchasingIdNot(
                            req.getPurchasingNumber(),
                            clientData.getClientId(),
                            purchasingId
                    )) {
                return new ResponseInBoolean(false, "Nomor faktur sudah ada");
            }

            // =====================================================
            // LOAD SUPPLIER
            // =====================================================
            SupplierEntity supplier = supplierRepository
                    .findFirstBySupplierIdAndDeletedAtIsNullAndClientEntity_ClientId(
                            req.getSupplierId(),
                            clientData.getClientId()
                    )
                    .orElseThrow(() -> new RuntimeException("Supplier tidak ada"));

            // =====================================================
            // LOAD PURCHASING
            // =====================================================
            PurchasingEntity purchasing = purchasingRepository
                    .findFirstByClientEntity_ClientIdAndPurchasingIdAndPurchasingDetailEntitiesIsNotNullAndDeletedAtIsNull(
                            clientData.getClientId(),
                            purchasingId
                    )
                    .orElseThrow(() -> new RuntimeException("Data pembelian tidak ada"));

            // =====================================================
            // UPDATE HEADER
            // =====================================================
            purchasing.setPurchasingNumber(req.getPurchasingNumber());
            purchasing.setSupplierEntity(supplier);
            purchasing.setTotalPrice(req.getTotalPrice());
            purchasing.setTotalDiscount(req.getTotalDisc());
            purchasing.setSubtotal(req.getSubtotal());
            purchasing.setPoDate(LocalDate.parse(req.getPoDate()).atStartOfDay());
            boolean wasCash = purchasing.isCash();
            purchasing.setCash(req.isCash());
            if (req.isCash()) {
                purchasing.setPaid(true);
            } else if (wasCash) {
                purchasing.setPaid(false);
            }
            purchasing.setAccountEntity(accountData);

            if (!req.isCash()) {
                purchasing.setPoDueDate(LocalDate.parse(req.getPoDueDate()).atStartOfDay());
            }

            purchasingRepository.save(purchasing);

            // =====================================================
            // LOAD OLD DETAIL
            // =====================================================
            List<PurchasingDetailEntity> oldDetails =
                    purchasingDetailRepository
                            .findAllByPurchasingEntity_PurchasingIdOrderByPurchasingDetailIdDesc(
                                    purchasingId
                            );

            Map<Long, PurchasingDetailEntity> oldMap = oldDetails.stream()
                    .collect(Collectors.toMap(
                            PurchasingDetailEntity::getProductId,
                            Function.identity(),
                            (a, b) -> b
                    ));

            Map<Long, PurchasingDetailDTO> newMap = req.getPembelianDetailDTOS()
                    .stream()
                    .filter(Objects::nonNull)
                    .collect(Collectors.toMap(
                            PurchasingDetailDTO::getProductId,
                            Function.identity(),
                            (a, b) -> b
                    ));

            Set<Long> productIds = new HashSet<>();
            productIds.addAll(oldMap.keySet());
            productIds.addAll(newMap.keySet());

            // =====================================================
            // LOAD ALL PRODUCT SEKALI
            // =====================================================
            Map<Long, ProductEntity> productMap =
                    productRepository
                            .findAllByProductIdInAndDeletedAtIsNull(productIds)
                            .stream()
                            .collect(Collectors.toMap(
                                    ProductEntity::getProductId,
                                    Function.identity()
                            ));

            // =====================================================
            // DELTA STOCK
            // =====================================================
            System.out.println("Otw delta stock");
            for (Long productId : productIds) {
                System.out.println("Entering delta stock : " + productId);
                lastProduct = String.valueOf(productId);

                PurchasingDetailEntity oldDetail = oldMap.get(productId);
                PurchasingDetailDTO newDetail = newMap.get(productId);

                ProductEntity product = productMap.get(productId);

                if (product == null) {
                    throw new RuntimeException(
                            "Produk ID " + productId + " tidak ditemukan"
                    );
                }

                long oldQty = oldDetail == null ? 0 : oldDetail.getQty();
                long newQty = newDetail == null ? 0 : newDetail.getQty();
                long delta = newQty - oldQty;

                boolean hasChange = false;

                // ==========================
                // UPDATE MASTER PRODUCT
                // ==========================

                if (newDetail != null) {
                    if (newDetail.getPrice() != null &&
                            !newDetail.getPrice().equals(product.getSupplierPrice())) {

                        product.setSupplierPrice(newDetail.getPrice());
                        hasChange = true;
                    }

                    if (newDetail.getName() != null &&
                            !newDetail.getName().equals(product.getFullName())) {

                        product.setFullName(newDetail.getName());
                        hasChange = true;
                    }
                }

                // ==========================
                // UPDATE STOCK
                // ==========================
                System.out.println("Delta value : " + delta);
                if (delta != 0) {

                    long newStock = product.getStock() + delta;

                    product.setStock(newStock);

                    stockMovementService.insertKartuStok(
                            new AdjustStockDTO(
                                    product,
                                    purchasing.getPurchasingNumber(),
                                    TipeKartuStok.KOREKSI_PEMBELIAN,
                                    delta > 0 ? delta : 0L,
                                    delta < 0 ? Math.abs(delta) : 0L,
                                    newStock,
                                    clientData,
                                    LocalDate.parse(req.getPoDate()).atStartOfDay()
                            )
                    );

                    hasChange = true;
                }

                System.out.println("Is it has change : " + hasChange);
                if (hasChange) {
                    productRepository.save(product);
                }
            }

            // =====================================================
            // DELETE DETAIL LAMA
            // =====================================================
            System.out.println("Otw delete data lama : " + purchasingId);
            purchasingDetailRepository
                    .deleteAllByPurchasingEntity_PurchasingId(purchasingId);

            // ======= PART 2 LANJUT DARI SINI =======
            // =====================================================
            // INSERT DETAIL BARU
            // =====================================================
            List<ProductPricesEntity> productPricesToSave = new ArrayList<>();

            System.out.println("Otw insert detail baru");
            for (PurchasingDetailDTO dto : req.getPembelianDetailDTOS()) {
                System.out.println("DTO : " + dto);
                if (dto == null) {
                    continue;
                }

                ProductEntity product = productMap.get(dto.getProductId());

                if (product == null) {
                    throw new RuntimeException(
                            "Produk ID " + dto.getProductId() + " tidak ditemukan"
                    );
                }

                PurchasingDetailEntity detail = new PurchasingDetailEntity();

                detail.setProductId(product.getProductId());
                detail.setShortName(product.getShortName());
                detail.setFullName(product.getFullName());

                detail.setQty(dto.getQty());
                detail.setPrice(dto.getPrice());
                detail.setDiscAmount(dto.getDiscAmount());
                detail.setTotalPrice(dto.getTotal());

                detail.setMarkup1(dto.getMarkup1());
                detail.setHargaJual1(dto.getHargaJual1());

                detail.setMarkup2(dto.getMarkup2());
                detail.setHargaJual2(dto.getHargaJual2());

                detail.setMarkup3(dto.getMarkup3());
                detail.setHargaJual3(dto.getHargaJual3());

                detail.setPurchasingEntity(purchasing);

                purchasingDetailRepository.save(detail);

                List<ProductPricesEntity> prices =
                        productPricesRepository
                                .findAllByProductEntity_ProductIdOrderByProductPricesIdAsc(
                                        product.getProductId()
                                );

                if (!prices.isEmpty()) {

                    if (prices.size() >= 1 && dto.getHargaJual1() != null) {
                        prices.get(0).setPrice(dto.getHargaJual1());
                        prices.get(0).setPercentage(dto.getMarkup1());
                    }

                    if (prices.size() >= 2 && dto.getHargaJual2() != null) {
                        prices.get(1).setPrice(dto.getHargaJual2());
                        prices.get(1).setPercentage(dto.getMarkup2());
                    }

                    if (prices.size() >= 3 && dto.getHargaJual3() != null) {
                        prices.get(2).setPrice(dto.getHargaJual3());
                        prices.get(2).setPercentage(dto.getMarkup3());
                    }

                    productPricesToSave.addAll(prices);
                }
            }

            // =====================================================
            // SAVE PRODUCT PRICES SEKALI
            // =====================================================
            if (!productPricesToSave.isEmpty()) {
                productPricesRepository.saveAll(productPricesToSave);
            }

            return new ResponseInBoolean(
                    true,
                    "Data berhasil disimpan"
            );

        } catch (Exception e) {

            TransactionAspectSupport
                    .currentTransactionStatus()
                    .setRollbackOnly();

            return new ResponseInBoolean(
                    false,
                    e.getMessage() + " (ERROR di produk: " + lastProduct + ")"
            );
        }
    }

//    @Transactional
//    public ResponseInBoolean editTransaction(
//            Long purchasingId,
//            CreatePurchasingRequest req,
//            AccountEntity accountData
//    ) {
//        String lastProduct = "-";
//        ClientEntity clientData = accountData.getClientEntity();
//        // =========================
//        // DUPLICATE CHECK
//        // =========================
//        boolean duplicate = purchasingRepository
//                .existsByPurchasingNumberAndClientEntity_ClientIdAndDeletedAtIsNullAndPurchasingIdNot(
//                        req.getPurchasingNumber(), clientData.getClientId(), purchasingId
//                );
//        if (duplicate) {
//            return new ResponseInBoolean(false, "Nomor faktur sudah ada");
//        }
//
//        try {
//            // =========================
//            // VALIDASI SUPPLIER
//            // =========================
//            SupplierEntity supplier = supplierRepository
//                    .findFirstBySupplierIdAndDeletedAtIsNullAndClientEntity_ClientId(
//                            req.getSupplierId(), clientData.getClientId()
//                    )
//                    .orElseThrow(() -> new RuntimeException("Supplier tidak ada"));
//
//            // =========================
//            // VALIDASI PURCHASING
//            // =========================
//            PurchasingEntity purchasing = purchasingRepository.findFirstByClientEntity_ClientIdAndPurchasingIdAndPurchasingDetailEntitiesIsNotNullAndDeletedAtIsNull(
//                            clientData.getClientId(), purchasingId
//                    )
//                    .orElseThrow(() -> new RuntimeException("Data pembelian tidak ada"));
//
//            // =========================
//            // UPDATE HEADER
//            // =========================
//            purchasing.setPurchasingNumber(req.getPurchasingNumber());
//            purchasing.setSupplierEntity(supplier);
//            purchasing.setTotalPrice(req.getTotalPrice());
//            purchasing.setTotalDiscount(req.getTotalDisc());
//            purchasing.setSubtotal(req.getSubtotal());
//            purchasing.setPoDate(LocalDate.parse(req.getPoDate()).atStartOfDay());
//            purchasing.setCash(req.isCash());
//            purchasing.setAccountEntity(accountData);
//            if (!req.isCash()) {
//                purchasing.setPoDueDate(LocalDate.parse(req.getPoDueDate()).atStartOfDay());
//            }
//
//            purchasingRepository.save(purchasing);
//
//            // =========================
//            // MAP DETAIL LAMA
//            // =========================
//            List<PurchasingDetailEntity> oldDetails =
//                    purchasingDetailRepository.findAllByPurchasingEntity_PurchasingIdOrderByPurchasingDetailIdDesc(purchasingId);
//
//            Map<Long, PurchasingDetailEntity> oldMap = oldDetails.stream()
//                    .collect(java.util.stream.Collectors.toMap(
//                            PurchasingDetailEntity::getProductId,
//                            java.util.function.Function.identity()));
//
////            Map<String, PurchasingDetailEntity> oldMap = new HashMap<>();
////            for (PurchasingDetailEntity d : oldDetails) {
////                oldMap.put(d.getShortName(), d);
////            }
//
//            // =========================
//            // MAP DETAIL BARU
//            // =========================
//            Map<Long, PurchasingDetailDTO> newMap = req.getPembelianDetailDTOS().stream()
//                    .collect(java.util.stream.Collectors.toMap(
//                            PurchasingDetailDTO::getProductId,
//                            java.util.function.Function.identity()));
////            Map<String, PurchasingDetailDTO> newMap = new HashMap<>();
////            for (PurchasingDetailDTO dto : req.getPembelianDetailDTOS()) {
////                if (dto != null) {
////                    newMap.put(dto.getCode(), dto);
////                }
////            }
//
//            // =========================
//            // UNION SEMUA PRODUK
//            // =========================
//            Set<Long> productIds = new HashSet<>();
//            productIds.addAll(oldMap.keySet());
//            productIds.addAll(newMap.keySet());
//
//            Map<Long, ProductEntity> productCache = new HashMap<>();
//
//
//            // =========================
//            // DELTA STOCK LOOP
//            // =========================
//            for (Long productId : productIds) {
//                System.out.println("Product ids : " + productId);
//
//                PurchasingDetailEntity oldDetail = oldMap.get(productId);
//                PurchasingDetailDTO newDetail = newMap.get(productId);
//
//                long oldQty = oldDetail != null ? oldDetail.getQty() : 0L;
//                long newQty = newDetail != null ? newDetail.getQty() : 0L;
//                long delta = newQty - oldQty;
//
//                if (delta == 0) {
//                    continue;
//                }
//
//                lastProduct = String.valueOf(productId);
//
//                ProductEntity product = productRepository
//                        .findFirstByProductIdAndDeletedAtIsNull(productId)
//                        .orElseThrow(() -> new RuntimeException("Produk ID " + productId + " tidak ditemukan"));
//
////                long newStock = product.getStock() - delta;
//
//
////                ProductEntity product = productRepository.findAndLockProduct(
////                        newDetail != null ? newDetail.getName() : oldDetail.getFullName(),
////                        code,
////                        clientData.getClientId()
////                );
//
//                boolean hasChange = false;
//
//                // =========================
//                // UPDATE SEMUA FIELD NON-STOK
//                // =========================
//                if (newDetail != null) {
//                    if (newDetail.getPrice() != null
//                            && !newDetail.getPrice().equals(product.getSupplierPrice())) {
//                        product.setSupplierPrice(newDetail.getPrice());
//                        hasChange = true;
//                    }
//
//                    if (newDetail.getName() != null && !newDetail.getName().equals(product.getFullName())) {
//                        product.setFullName(newDetail.getName());
//                        hasChange = true;
//                    }
//
//                    // tambahkan field lain di sini bila ada
//                }
//
//                // =========================
//                // UPDATE STOK (HANYA JIKA QTY BERUBAH)
//                // =========================
//
//                if (delta != 0) {
//                    long newStock = product.getStock() + delta;
//                    product.setStock(newStock);
//                    hasChange = true;
//
//                    stockMovementService.insertKartuStok(new AdjustStockDTO(
//                            product,
//                            purchasing.getPurchasingNumber(),
//                            TipeKartuStok.KOREKSI_PEMBELIAN,
//                            delta > 0 ? delta : 0L,
//                            delta < 0 ? Math.abs(delta) : 0L,
//                            newStock,
//                            clientData,
//                            LocalDate.parse(req.getPoDate()).atStartOfDay()
//                    ));
//                }
//
//                // =========================
//                // SAVE JIKA ADA PERUBAHAN APA PUN
//                // =========================
//                if (hasChange) {
//                    productRepository.save(product);
//                }
//            }
//
//            System.out.println("req pembelian dto : " + req.getPembelianDetailDTOS());
//
//            // =========================
//            // REPLACE DETAIL
//            // =========================
//            purchasingDetailRepository.deleteAllByPurchasingEntity_PurchasingId(purchasingId);
//
//            for (PurchasingDetailDTO dto : req.getPembelianDetailDTOS()) {
//                System.out.println("Entering loop dto : " + dto);
//                if (dto == null) continue;
//
//                ProductEntity product = productRepository
//                        .findFirstByProductIdAndDeletedAtIsNull(dto.getProductId())
//                        .orElseThrow(() -> new RuntimeException("Produk ID " + dto.getProductId() + " tidak ditemukan"));
//
////                ProductEntity product = productRepository.findAndLockProduct(
////                        dto.getName(),
////                        dto.getCode(),
////                        clientData.getClientId()
////                );
//
//                PurchasingDetailEntity detail = new PurchasingDetailEntity();
//                detail.setProductId(dto.getProductId());
//                detail.setShortName(product.getShortName());
//                detail.setFullName(product.getFullName());
//                detail.setQty(dto.getQty());
//                detail.setPrice(dto.getPrice());
//                detail.setDiscAmount(dto.getDiscAmount());
//                detail.setTotalPrice(dto.getTotal());
//                detail.setPurchasingEntity(purchasing);
//
//                detail.setMarkup1(dto.getMarkup1());
//                detail.setHargaJual1(dto.getHargaJual1());
//                detail.setMarkup2(dto.getMarkup2());
//                detail.setHargaJual2(dto.getHargaJual2());
//                detail.setMarkup3(dto.getMarkup3());
//                detail.setHargaJual3(dto.getHargaJual3());
//
//                purchasingDetailRepository.save(detail);
//
//                // Update product prices
//                List<ProductPricesEntity> prices =
//                        productPricesRepository.findAllByProductEntity_ProductIdOrderByProductPricesIdAsc(
//                                product.getProductId()
//                        );
//
//                if (prices.size() > 0 && dto.getHargaJual1() != null) {
//                    prices.get(0).setPrice(dto.getHargaJual1());
//                    prices.get(0).setPercentage(dto.getMarkup1());
//                }
//                if (prices.size() > 1 && dto.getHargaJual2() != null) {
//                    prices.get(1).setPrice(dto.getHargaJual2());
//                    prices.get(1).setPercentage(dto.getMarkup2());
//                }
//                if (prices.size() > 2 && dto.getHargaJual3() != null) {
//                    prices.get(2).setPrice(dto.getHargaJual3());
//                    prices.get(2).setPercentage(dto.getMarkup3());
//                }
//
//                productPricesRepository.saveAll(prices);
//            }
//
//            return new ResponseInBoolean(true, "Data berhasil disimpan");
//
//        } catch (Exception e) {
//            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
//            return new ResponseInBoolean(false,
//                    e.getMessage() + " (ERROR di produk: " + lastProduct + ")");
//        }
//    }


    @Transactional
    public ResponseInBoolean payFaktur(Long clientId, LunaskanPembelianDTO req) {
        try {
            LinkedHashSet<Long> ids = new LinkedHashSet<>();
            if (req.getPembelianIds() != null) {
                for (Long id : req.getPembelianIds()) {
                    if (id != null) {
                        ids.add(id);
                    }
                }
            }
            if (ids.isEmpty() && req.getPembelianId() != null) {
                ids.add(req.getPembelianId());
            }
            if (ids.isEmpty()) {
                return new ResponseInBoolean(false, "Gagal lunaskan: data pembelian tidak ditemukan");
            }

            List<PurchasingEntity> rows = new ArrayList<>();
            Long supplierId = null;
            for (Long id : ids) {
                Optional<PurchasingEntity> optional = purchasingRepository
                        .findFirstByClientEntity_ClientIdAndPurchasingIdAndPurchasingDetailEntitiesIsNotNullAndDeletedAtIsNull(
                                clientId, id);

                if (optional.isEmpty()) {
                    return new ResponseInBoolean(false, "Gagal lunaskan: data pembelian tidak ditemukan");
                }

                PurchasingEntity purchasingEntity = optional.get();
                if (purchasingEntity.isCash() || purchasingEntity.isPaid()) {
                    return new ResponseInBoolean(false, "Gagal lunaskan: hanya faktur kredit yang belum lunas");
                }
                if (purchasingEntity.getSupplierEntity() == null
                        || purchasingEntity.getSupplierEntity().getSupplierId() == null) {
                    return new ResponseInBoolean(false, "Gagal lunaskan: supplier faktur tidak ditemukan");
                }

                Long currentSupplierId = purchasingEntity.getSupplierEntity().getSupplierId();
                if (supplierId == null) {
                    supplierId = currentSupplierId;
                } else if (!supplierId.equals(currentSupplierId)) {
                    return new ResponseInBoolean(false, "Gagal lunaskan: semua faktur harus dari supplier yang sama");
                }

                rows.add(purchasingEntity);
            }

            String filePath = null;
            String originalName = null;

            if ("transfer".equalsIgnoreCase(req.getJenisPembayaran()) && req.getBuktiPembayaran() != null && !req.getBuktiPembayaran().isEmpty()) {
                MultipartFile file = req.getBuktiPembayaran();
                originalName = file.getOriginalFilename();

                String uploadDir = "uploads/bukti/" + clientId + "/";
                File dir = new File(uploadDir);
                if (!dir.exists()) dir.mkdirs();

                String fileName = System.currentTimeMillis() + "_" + originalName;
                Path path = Paths.get(uploadDir + fileName);

                Files.copy(file.getInputStream(), path, StandardCopyOption.REPLACE_EXISTING);

                filePath = uploadDir + fileName;
            }

            for (PurchasingEntity purchasingEntity : rows) {
                purchasingEntity.setPaid(true);
                purchasingRepository.save(purchasingEntity);

                BuktiBayarEntity bukti = new BuktiBayarEntity();
                bukti.setOriginalName(originalName);
                bukti.setFilePath(filePath);
                bukti.setPurchasingEntity(purchasingEntity);
                bukti.setRekeningAsal(req.getRekeningAsal());
                bukti.setRekeningTujuan(req.getRekeningTujuan());
                bukti.setJenisBayar(req.getJenisPembayaran());
                buktiBayarRepository.save(bukti);
            }

            return new ResponseInBoolean(true, "Faktur berhasil dilunaskan");

        } catch (Exception e) {
            e.printStackTrace();
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return new ResponseInBoolean(false, "Terjadi kesalahan: " + e.getMessage());
        }
    }

    @Transactional
    public ResponseInBoolean cancelPayFaktur(Long clientId, Long pembelianId) {
        try {
            Optional<PurchasingEntity> optional = purchasingRepository
                    .findFirstByClientEntity_ClientIdAndPurchasingIdAndPurchasingDetailEntitiesIsNotNullAndDeletedAtIsNull(
                            clientId, pembelianId);

            if (optional.isEmpty()) {
                return new ResponseInBoolean(false, "Gagal membatalkan pelunasan: data tidak ditemukan");
            }

            PurchasingEntity purchasingEntity = optional.get();
            if (purchasingEntity.isCash() || !purchasingEntity.isPaid()) {
                return new ResponseInBoolean(false, "Gagal membatalkan pelunasan: faktur ini belum lunas");
            }

            purchasingEntity.setPaid(false);
            purchasingRepository.save(purchasingEntity);

            Optional<BuktiBayarEntity> buktiOpt = buktiBayarRepository
                    .findByPurchasingEntity_PurchasingId(pembelianId);
            if (buktiOpt.isPresent()) {
                BuktiBayarEntity bukti = buktiOpt.get();
                String filePath = bukti.getFilePath();
                Long buktiId = bukti.getBuktiBayarId();
                long shared = filePath == null || filePath.isBlank() || buktiId == null
                        ? 0
                        : buktiBayarRepository.countByFilePathAndBuktiBayarIdNot(filePath, buktiId);
                buktiBayarRepository.delete(bukti);
                if (shared == 0 && filePath != null && !filePath.isBlank()) {
                    Files.deleteIfExists(Paths.get(filePath));
                }
            }

            return new ResponseInBoolean(true, "Pelunasan berhasil dibatalkan");
        } catch (Exception e) {
            e.printStackTrace();
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return new ResponseInBoolean(false, "Terjadi kesalahan: " + e.getMessage());
        }
    }

    public BuktiBayarDTO getBuktiPembayaran(Long pembelianId) {
        Optional<BuktiBayarEntity> opt = buktiBayarRepository.findByPurchasingEntity_PurchasingId(pembelianId);
        if (opt.isEmpty()) {
            return new BuktiBayarDTO();
        }

        BuktiBayarEntity data = opt.get();
        BuktiBayarDTO result = new BuktiBayarDTO();
        result.setBuktiBayarId(data.getBuktiBayarId());
        result.setOriginalName(data.getOriginalName());
        result.setFilePath(data.getFilePath());
        result.setJenisBayar(data.getJenisBayar());
        result.setRekeningAsal(data.getRekeningAsal());
        result.setRekeningTujuan(data.getRekeningTujuan());
        result.setTanggalBayar(data.getCreatedAt());
        return result;
    }

}
