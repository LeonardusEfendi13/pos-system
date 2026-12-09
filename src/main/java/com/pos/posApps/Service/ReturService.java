package com.pos.posApps.Service;

import com.pos.posApps.DTO.Dtos.AdjustStockDTO;
import com.pos.posApps.DTO.Dtos.CreateReturRequest;
import com.pos.posApps.DTO.Dtos.ResponseInBoolean;
import com.pos.posApps.DTO.Dtos.ReturDTO;
import com.pos.posApps.DTO.Dtos.ReturDetailDTO;
import com.pos.posApps.DTO.Dtos.ReturSaveResponseDTO;
import com.pos.posApps.DTO.Enum.EnumRole.StatusRetur;
import com.pos.posApps.DTO.Enum.EnumRole.TipeKartuStok;
import com.pos.posApps.Entity.AccountEntity;
import com.pos.posApps.Entity.ClientEntity;
import com.pos.posApps.Entity.ProductEntity;
import com.pos.posApps.Entity.ReturCounterEntity;
import com.pos.posApps.Entity.ReturDetailEntity;
import com.pos.posApps.Entity.ReturEntity;
import com.pos.posApps.Entity.SupplierEntity;
import com.pos.posApps.Entity.SupplierSalesEntity;
import com.pos.posApps.Repository.ProductRepository;
import com.pos.posApps.Repository.ReturCounterRepository;
import com.pos.posApps.Repository.ReturDetailRepository;
import com.pos.posApps.Repository.ReturRepository;
import com.pos.posApps.Repository.SupplierRepository;
import com.pos.posApps.Repository.SupplierSalesRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import static com.pos.posApps.Util.Generator.getCurrentTimestamp;

@Service
public class ReturService {
    private static final DateTimeFormatter DATE_PART = DateTimeFormatter.ofPattern("yyyyMMdd");

    @Autowired
    ReturRepository returRepository;

    @Autowired
    ReturDetailRepository returDetailRepository;

    @Autowired
    ReturCounterRepository returCounterRepository;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    SupplierRepository supplierRepository;

    @Autowired
    SupplierSalesRepository supplierSalesRepository;

    @Autowired
    StockMovementService stockMovementService;

    /** Business rule failure: rolls the whole operation back and shows the message. */
    static class ReturException extends RuntimeException {
        ReturException(String message) {
            super(message);
        }
    }

    /** One product's net stock change. Positive = goods come back (qty_in), negative = goods leave (qty_out). */
    private static final class StockLine {
        final String shortName;
        final String fullName;
        long delta;

        StockLine(String shortName, String fullName) {
            this.shortName = shortName;
            this.fullName = fullName;
        }
    }

    // ---------------------------------------------------------------- create

    @Transactional
    public ReturSaveResponseDTO create(CreateReturRequest req, AccountEntity account) {
        ClientEntity client = account.getClientEntity();
        try {
            List<ReturDetailDTO> lines = validateLines(req);
            SupplierEntity supplier = requireSupplier(req.getSupplierId(), client.getClientId());
            SupplierSalesEntity sales = requireSales(req.getSalesId(), supplier.getSupplierId());

            String returNumber = nextReturNumber();

            ReturEntity retur = new ReturEntity();
            retur.setReturNumber(returNumber);
            retur.setClientEntity(client);
            retur.setSupplierEntity(supplier);
            retur.setSalesEntity(sales);
            retur.setStatusRetur(StatusRetur.DISERAHKAN.name());
            retur.setCreatedBy(account);
            retur.setUpdatedBy(account);
            returRepository.save(retur);

            saveDetails(retur, lines);

            Map<String, StockLine> deltas = new TreeMap<>();
            addDeltas(deltas, lines, -1);
            moveStock(client, returNumber, deltas);

            return new ReturSaveResponseDTO(true, "Retur berhasil disimpan", retur.getReturId(), returNumber);
        } catch (ReturException e) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return new ReturSaveResponseDTO(false, e.getMessage(), null, null);
        }
    }

    // ------------------------------------------------------------------ edit

    @Transactional
    public ReturSaveResponseDTO edit(Long returId, CreateReturRequest req, AccountEntity account) {
        ClientEntity client = account.getClientEntity();
        try {
            ReturEntity retur = requireRetur(returId, client.getClientId());
            if (!StatusRetur.DISERAHKAN.name().equals(retur.getStatusRetur())) {
                throw new ReturException("Retur hanya bisa diubah saat status Diserahkan");
            }

            List<ReturDetailDTO> lines = validateLines(req);
            SupplierEntity supplier = requireSupplier(req.getSupplierId(), client.getClientId());
            SupplierSalesEntity sales = requireSales(req.getSalesId(), supplier.getSupplierId());

            List<ReturDetailEntity> oldDetails =
                    returDetailRepository.findAllByReturEntity_ReturIdAndDeletedAtIsNullOrderByReturDetailIdAsc(returId);

            // Net per product: the old qty comes back, the new qty goes out.
            Map<String, StockLine> deltas = new TreeMap<>();
            for (ReturDetailEntity old : oldDetails) {
                addDelta(deltas, old.getShortName(), old.getFullName(), old.getQty());
                old.setDeletedAt(getCurrentTimestamp());
                returDetailRepository.save(old);
            }
            addDeltas(deltas, lines, -1);

            retur.setSupplierEntity(supplier);
            retur.setSalesEntity(sales);
            retur.setUpdatedBy(account);
            returRepository.save(retur);
            saveDetails(retur, lines);

            moveStock(client, retur.getReturNumber(), deltas);

            return new ReturSaveResponseDTO(true, "Retur berhasil diubah", retur.getReturId(), retur.getReturNumber());
        } catch (ReturException e) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return new ReturSaveResponseDTO(false, e.getMessage(), null, null);
        }
    }

    // ---------------------------------------------------------------- status

    @Transactional
    public ResponseInBoolean updateStatus(Long returId, String newStatusText, AccountEntity account) {
        ClientEntity client = account.getClientEntity();
        try {
            StatusRetur newStatus = StatusRetur.parse(newStatusText);
            if (newStatus == null) {
                throw new ReturException("Status retur tidak valid");
            }
            ReturEntity retur = requireRetur(returId, client.getClientId());
            StatusRetur oldStatus = StatusRetur.parse(retur.getStatusRetur());
            boolean wasHolding = oldStatus != null && oldStatus.holdsStock();

            if (wasHolding != newStatus.holdsStock()) {
                List<ReturDetailEntity> details =
                        returDetailRepository.findAllByReturEntity_ReturIdAndDeletedAtIsNullOrderByReturDetailIdAsc(returId);
                // Leaving the holding states returns the goods (+), entering them takes them out again (-).
                int sign = newStatus.holdsStock() ? -1 : 1;
                Map<String, StockLine> deltas = new TreeMap<>();
                for (ReturDetailEntity detail : details) {
                    addDelta(deltas, detail.getShortName(), detail.getFullName(), sign * detail.getQty());
                }
                moveStock(client, retur.getReturNumber(), deltas);
            }

            retur.setStatusRetur(newStatus.name());
            retur.setUpdatedBy(account);
            returRepository.save(retur);
            return new ResponseInBoolean(true, "Status retur berhasil diubah");
        } catch (ReturException e) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return new ResponseInBoolean(false, e.getMessage());
        }
    }

    // ---------------------------------------------------------------- delete

    @Transactional
    public ResponseInBoolean delete(Long returId, AccountEntity account) {
        ClientEntity client = account.getClientEntity();
        try {
            ReturEntity retur = requireRetur(returId, client.getClientId());
            StatusRetur status = StatusRetur.parse(retur.getStatusRetur());
            List<ReturDetailEntity> details =
                    returDetailRepository.findAllByReturEntity_ReturIdAndDeletedAtIsNullOrderByReturDetailIdAsc(returId);

            if (status != null && status.holdsStock()) {
                Map<String, StockLine> deltas = new TreeMap<>();
                for (ReturDetailEntity detail : details) {
                    addDelta(deltas, detail.getShortName(), detail.getFullName(), detail.getQty());
                }
                moveStock(client, retur.getReturNumber(), deltas);
            }

            LocalDateTime now = getCurrentTimestamp();
            for (ReturDetailEntity detail : details) {
                detail.setDeletedAt(now);
                returDetailRepository.save(detail);
            }
            retur.setDeletedAt(now);
            retur.setUpdatedBy(account);
            returRepository.save(retur);
            return new ResponseInBoolean(true, "Retur berhasil dihapus");
        } catch (ReturException e) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return new ResponseInBoolean(false, e.getMessage());
        }
    }

    // ----------------------------------------------------------------- reads

    @Transactional(readOnly = true)
    public ReturDTO getById(Long returId, Long clientId) {
        Optional<ReturEntity> retur = returRepository
                .findFirstByReturIdAndClientEntity_ClientIdAndDeletedAtIsNull(returId, clientId);
        ReturDTO dto = retur.map(this::toDto).orElse(null);
        if (dto != null) {
            // The edit screen needs the product id and the current stock of every line.
            for (ReturDetailDTO detail : dto.getDetails()) {
                ProductEntity product = productRepository
                        .findFirstByFullNameAndShortNameAndClientEntity_ClientIdAndDeletedAtIsNull(
                                detail.getFullName(), detail.getShortName(), clientId)
                        .orElse(null);
                if (product != null) {
                    detail.setProductId(product.getProductId());
                    detail.setStok(product.getStock());
                }
            }
        }
        return dto;
    }

    @Transactional(readOnly = true)
    public List<ReturDTO> search(
            Long clientId,
            LocalDateTime startDate,
            LocalDateTime endDate,
            String status,
            String search
    ) {
        List<ReturDTO> rows = new ArrayList<>();
        for (ReturEntity retur : returRepository.search(
                clientId,
                startDate,
                endDate,
                status == null ? "" : status,
                search == null ? "" : search.trim())) {
            rows.add(toDto(retur));
        }
        return rows;
    }

    // --------------------------------------------------------------- helpers

    private ReturDTO toDto(ReturEntity retur) {
        List<ReturDetailDTO> details = new ArrayList<>();
        long jumlah = 0;
        for (ReturDetailEntity detail : retur.getReturDetailEntities()) {
            if (detail.getDeletedAt() != null) {
                continue;
            }
            long qty = detail.getQty() == null ? 0 : detail.getQty();
            jumlah += qty;
            details.add(new ReturDetailDTO(detail.getShortName(), detail.getFullName(), qty, detail.getReason()));
        }
        SupplierEntity supplier = retur.getSupplierEntity();
        SupplierSalesEntity sales = retur.getSalesEntity();
        AccountEntity updater = retur.getUpdatedBy();
        return new ReturDTO(
                retur.getReturId(),
                retur.getReturNumber(),
                retur.getCreatedAt(),
                supplier == null ? null : supplier.getSupplierId(),
                supplier == null ? null : supplier.getSupplierName(),
                sales == null ? null : sales.getSalesId(),
                sales == null ? null : sales.getSalesName(),
                sales == null ? null : sales.getSalesPhone(),
                retur.getStatusRetur(),
                updater == null || updater.getName() == null || updater.getName().isBlank() ? "Unknown" : updater.getName(),
                details.size(),
                jumlah,
                details
        );
    }

    private ReturEntity requireRetur(Long returId, Long clientId) {
        return returRepository.findFirstByReturIdAndClientEntity_ClientIdAndDeletedAtIsNull(returId, clientId)
                .orElseThrow(() -> new ReturException("Data retur tidak ditemukan"));
    }

    private SupplierEntity requireSupplier(Long supplierId, Long clientId) {
        if (supplierId == null) {
            throw new ReturException("Supplier wajib dipilih");
        }
        SupplierEntity supplier = supplierRepository
                .findFirstBySupplierIdAndClientEntity_ClientIdAndDeletedAtIsNull(supplierId, clientId);
        if (supplier == null) {
            throw new ReturException("Supplier tidak ditemukan");
        }
        return supplier;
    }

    private SupplierSalesEntity requireSales(Long salesId, Long supplierId) {
        if (salesId == null) {
            throw new ReturException("Sales wajib dipilih");
        }
        return supplierSalesRepository
                .findFirstBySalesIdAndSupplierEntity_SupplierIdAndDeletedAtIsNull(salesId, supplierId)
                .orElseThrow(() -> new ReturException("Sales tidak ditemukan untuk supplier ini"));
    }

    private List<ReturDetailDTO> validateLines(CreateReturRequest req) {
        if (req == null || req.getDetails() == null || req.getDetails().isEmpty()) {
            throw new ReturException("Barang retur belum diisi");
        }
        for (ReturDetailDTO line : req.getDetails()) {
            if (line.getShortName() == null || line.getShortName().isBlank()
                    || line.getFullName() == null || line.getFullName().isBlank()) {
                throw new ReturException("Barang retur tidak valid");
            }
            if (line.getQty() == null || line.getQty() <= 0) {
                throw new ReturException("Qty " + line.getShortName() + " harus lebih dari 0");
            }
        }
        return req.getDetails();
    }

    private void saveDetails(ReturEntity retur, List<ReturDetailDTO> lines) {
        for (ReturDetailDTO line : lines) {
            ReturDetailEntity detail = new ReturDetailEntity();
            detail.setReturEntity(retur);
            detail.setShortName(line.getShortName());
            detail.setFullName(line.getFullName());
            detail.setQty(line.getQty());
            String reason = line.getReason() == null ? "" : line.getReason().trim();
            detail.setReason(reason.isEmpty() ? null : reason);
            returDetailRepository.save(detail);
        }
    }

    private void addDeltas(Map<String, StockLine> deltas, List<ReturDetailDTO> lines, int sign) {
        for (ReturDetailDTO line : lines) {
            addDelta(deltas, line.getShortName(), line.getFullName(), sign * line.getQty());
        }
    }

    // Same product on several lines is summed. The key also fixes the lock order (no deadlocks).
    private void addDelta(Map<String, StockLine> deltas, String shortName, String fullName, long delta) {
        String key = shortName + "\u0000" + fullName;
        deltas.computeIfAbsent(key, ignored -> new StockLine(shortName, fullName)).delta += delta;
    }

    /**
     * Applies the net stock changes and writes one RETUR kartu stok row per product.
     * Locks every product first and checks all of them before changing anything.
     */
    private void moveStock(ClientEntity client, String returNumber, Map<String, StockLine> deltas) {
        Map<String, ProductEntity> locked = new TreeMap<>();
        for (Map.Entry<String, StockLine> entry : deltas.entrySet()) {
            StockLine line = entry.getValue();
            if (line.delta == 0) {
                continue;
            }
            ProductEntity product = productRepository.findAndLockProduct(
                    line.fullName, line.shortName, client.getClientId());
            if (product == null) {
                throw new ReturException("Produk " + line.shortName + " tidak ditemukan");
            }
            long stock = product.getStock() == null ? 0 : product.getStock();
            if (stock + line.delta < 0) {
                throw new ReturException(
                        "Stok " + line.shortName + " tidak cukup (tersedia " + stock
                                + ", retur " + (-line.delta) + ")");
            }
            locked.put(entry.getKey(), product);
        }

        LocalDateTime now = getCurrentTimestamp();
        for (Map.Entry<String, ProductEntity> entry : locked.entrySet()) {
            ProductEntity product = entry.getValue();
            long delta = deltas.get(entry.getKey()).delta;
            long newStock = (product.getStock() == null ? 0 : product.getStock()) + delta;
            product.setStock(newStock);
            productRepository.save(product);
            stockMovementService.insertKartuStok(new AdjustStockDTO(
                    product,
                    returNumber,
                    TipeKartuStok.RETUR,
                    delta > 0 ? delta : 0L,
                    delta < 0 ? -delta : 0L,
                    newStock,
                    client,
                    now
            ));
        }
    }

    // RT + yyyyMMdd + 3 digits, own daily counter (row-locked so two saves never share a number).
    private String nextReturNumber() {
        LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Jakarta"));
        Optional<ReturCounterEntity> counterOpt = returCounterRepository.findByCounterDateForUpdate(today);
        long counter;
        if (counterOpt.isPresent()) {
            ReturCounterEntity existing = counterOpt.get();
            counter = existing.getLastCounter() + 1;
            existing.setLastCounter(counter);
            returCounterRepository.save(existing);
        } else {
            counter = 1L;
            ReturCounterEntity created = new ReturCounterEntity();
            created.setCounterDate(today);
            created.setLastCounter(counter);
            returCounterRepository.save(created);
        }
        return "RT" + today.format(DATE_PART) + String.format("%03d", counter);
    }
}
