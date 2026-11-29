package com.pos.posApps.Service;

import com.lowagie.text.*;
import com.lowagie.text.Font;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.pos.posApps.DTO.Dtos.*;
import com.pos.posApps.Entity.PaymentTypeEntity;
import com.pos.posApps.Entity.ProductEntity;
import com.pos.posApps.Entity.PurchasingEntity;
import com.pos.posApps.Entity.SupplierEntity;
import com.pos.posApps.Repository.PaymentTypeRepository;
import com.pos.posApps.Repository.ProductRepository;
import com.pos.posApps.Repository.PurchasingRepository;
import com.pos.posApps.Repository.SupplierRepository;
import com.pos.posApps.Repository.TransactionDetailRepository;
import com.pos.posApps.Repository.TransactionRepository;
import com.pos.posApps.Util.LaporanPenjualanBarangView;
import com.pos.posApps.Util.PaymentBreakdown;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import com.lowagie.text.pdf.PdfWriter;

import java.awt.*;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Year;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.stream.Collectors;

import static java.awt.Color.LIGHT_GRAY;

@Service
public class LaporanService {
    @Autowired
    TransactionRepository transactionRepository;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    PurchasingRepository purchasingRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    TransactionDetailRepository transactionDetailRepository;

    @Autowired
    SupplierRepository supplierRepository;

    @Autowired
    PaymentTypeRepository paymentTypeRepository;

    // Report card order: the cash type first, the credit type last, others by id
    private List<String> paymentTypeOrder(Long clientId) {
        List<PaymentTypeEntity> types = paymentTypeRepository
                .findByClientEntity_ClientIdAndDeletedAtIsNullOrderByPaymentTypeIdAsc(clientId);
        List<String> order = new ArrayList<>();
        types.stream().filter(type -> "cash".equals(type.getBehavior())).forEach(type -> order.add(type.getName()));
        types.stream()
                .filter(type -> !"cash".equals(type.getBehavior()) && !"credit".equals(type.getBehavior()))
                .forEach(type -> order.add(type.getName()));
        types.stream().filter(type -> "credit".equals(type.getBehavior())).forEach(type -> order.add(type.getName()));
        return order;
    }

    public String getTotalAsset(long clientId) {
        return getTotalAsset(clientId, null, null, null);
    }

    // Same products as the report table (live, priced), narrowed by the same filters
    public String getTotalAsset(long clientId, Long categoryId, String supplierId, String q) {
        return formatRupiah(sumInventoryValue(clientId, categoryId, supplierId, q));
    }

    private BigDecimal sumInventoryValue(long clientId, Long categoryId, String supplierId, String q) {
        List<Object> args = new ArrayList<>(List.of(clientId));
        String sql = """
                SELECT COALESCE(SUM(COALESCE(p.stock, 0) * COALESCE(p.supplier_price, 0)), 0)
                FROM product p
                WHERE p.client_id = ?
                  AND p.deleted_at IS NULL
                  AND EXISTS (SELECT 1 FROM product_prices pp WHERE pp.product_id = p.product_id)
                """ + searchFilter(q, args) + categoryFilter(clientId, categoryId, args) + supplierFilter(supplierId, args);
        return jdbcTemplate.queryForObject(sql, BigDecimal.class, args.toArray());
    }

    /**
     * Limits product p to one supplier, or to products without a supplier when
     * supplierId is "none". Blank or invalid input means no clause.
     */
    private String supplierFilter(String supplierId, List<Object> args) {
        if (supplierId == null) {
            return "";
        }
        String value = supplierId.trim();
        if (NO_SUPPLIER.equals(value)) {
            return " AND p.supplier_id IS NULL ";
        }
        if (!value.matches("[1-9]\\d{0,17}")) {
            return "";
        }
        args.add(Long.parseLong(value));
        return " AND p.supplier_id = ? ";
    }

    /**
     * Matches short or full name, treating the search text literally. Blank
     * means no clause. Shared by the table, the total, and the PDF.
     */
    private String searchFilter(String q, List<Object> args) {
        String needle = q == null ? "" : q.trim();
        if (needle.isEmpty()) {
            return "";
        }
        String pattern = "%" + needle
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_") + "%";
        args.add(pattern);
        args.add(pattern);
        return " AND (p.short_name ILIKE ? OR p.full_name ILIKE ?) ";
    }

    /**
     * Limits product p to a category and all its subcategories, appending the
     * parameters to args. No category means no clause.
     */
    private String categoryFilter(long clientId, Long categoryId, List<Object> args) {
        if (categoryId == null) {
            return "";
        }
        args.add(categoryId);
        args.add(clientId);
        return """
                  AND p.category_id IN (
                      WITH RECURSIVE tree AS (
                          SELECT c.category_id
                          FROM category c
                          WHERE c.category_id = ?
                            AND c.client_id = ?
                            AND c.deleted_at IS NULL
                          UNION ALL
                          SELECT child.category_id
                          FROM category child
                          JOIN tree ON child.parent_id = tree.category_id
                          WHERE child.deleted_at IS NULL
                      )
                      SELECT category_id FROM tree
                  )
                """;
    }

    public Page<LaporanNilaiPersediaanDTO> getLaporanNilaiPersediaan(long clientId, Pageable pageable) {
        Page<Long> productIdsPage = productRepository.findProductIds(clientId, pageable);
        List<ProductEntity> products = productRepository.findAllById(productIdsPage.getContent());
        List<LaporanNilaiPersediaanDTO> dtos = products.stream()
                .sorted(Comparator.comparing(ProductEntity::getFullName))
                .map(product -> new LaporanNilaiPersediaanDTO(
                        product.getShortName(),
                        product.getFullName(),
                        product.getStock(),
                        product.getSupplierPrice(),
                        product.getProductPricesEntity().isEmpty()
                                ? BigDecimal.ZERO
                                : product.getProductPricesEntity().get(0).getPrice(),
                        BigDecimal.valueOf(product.getStock()).multiply(product.getSupplierPrice())
                ))
                .toList();

        return new PageImpl<>(dtos, pageable, productIdsPage.getTotalElements());
    }

    // supplierId value that selects products without a supplier
    private static final String NO_SUPPLIER = "none";

    private static final Map<String, String> NILAI_PERSEDIAAN_SORT = Map.of(
            "shortName", "LOWER(p.short_name)",
            "fullName", "LOWER(p.full_name)",
            "qty", "p.stock",
            "supplierPrice", "p.supplier_price",
            "hargaJual", "harga_jual",
            "totalPrice", "total_price"
    );

    // Filter, sort, and page in one query; the first price row is harga jual
    public Page<LaporanNilaiPersediaanDTO> searchLaporanNilaiPersediaan(
            long clientId,
            String q,
            Long categoryId,
            String supplierId,
            String sort,
            String dir,
            Pageable pageable) {
        String baseFrom = """
                FROM product p
                JOIN LATERAL (
                    SELECT pp.price
                    FROM product_prices pp
                    WHERE pp.product_id = p.product_id
                    ORDER BY pp.product_prices_id
                    LIMIT 1
                ) fp ON TRUE
                WHERE p.client_id = ?
                  AND p.deleted_at IS NULL
                """;
        List<Object> filterArgs = new ArrayList<>(List.of(clientId));
        String from = baseFrom
                + searchFilter(q, filterArgs)
                + categoryFilter(clientId, categoryId, filterArgs)
                + supplierFilter(supplierId, filterArgs);

        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) " + from, Long.class, filterArgs.toArray());

        // Map.of rejects null keys, and no sort is the default request
        String orderColumn = sort == null
                ? "LOWER(p.full_name)"
                : NILAI_PERSEDIAAN_SORT.getOrDefault(sort, "LOWER(p.full_name)");
        String orderDir = "desc".equalsIgnoreCase(dir) ? "DESC" : "ASC";
        String sql = """
                SELECT p.short_name,
                       p.full_name,
                       p.stock,
                       p.supplier_price,
                       COALESCE(fp.price, 0) AS harga_jual,
                       COALESCE(p.stock, 0) * COALESCE(p.supplier_price, 0) AS total_price
                """ + from + " ORDER BY " + orderColumn + " " + orderDir + ", p.product_id LIMIT ? OFFSET ?";

        List<LaporanNilaiPersediaanDTO> rows = jdbcTemplate.query(
                sql,
                (rs, rowNum) -> new LaporanNilaiPersediaanDTO(
                        rs.getString("short_name"),
                        rs.getString("full_name"),
                        rs.getObject("stock") == null ? null : rs.getLong("stock"),
                        rs.getBigDecimal("supplier_price"),
                        rs.getBigDecimal("harga_jual"),
                        rs.getBigDecimal("total_price")),
                pageArgs(filterArgs, pageable));

        return new PageImpl<>(rows, pageable, total == null ? 0 : total);
    }

    private Object[] pageArgs(List<Object> filterArgs, Pageable pageable) {
        List<Object> args = new ArrayList<>(filterArgs);
        args.add(pageable.getPageSize());
        args.add(pageable.getOffset());
        return args.toArray();
    }


    public List<LaporanPenjualanPerWaktuDTO> getLaporanPenjualanDataByPeriode(
            Long clientId,
            LocalDateTime startDate,
            LocalDateTime endDate,
            Long customerId,
            String filterOptions
    ) {

        String filter = filterOptions != null ? filterOptions.toLowerCase() : "day";

        // 1️⃣ Ambil data yang SUDAH teragregasi
        List<Object[]> rawData =
                transactionRepository.getLaporanPenjualanPerWaktuRaw(
                        clientId, startDate, endDate, customerId, filter
                );

        // 2️⃣ Convert ke Map (PERIOD -> DTO)
        Map<String, LaporanPenjualanPerWaktuDTO> dbMap = rawData.stream()
                .collect(Collectors.toMap(
                        row -> (String) row[0],
                        row -> new LaporanPenjualanPerWaktuDTO(
                                (String) row[0],
                                money(row[1]),
                                money(row[2]),
                                row[3] == null ? 0L : ((Number) row[3]).longValue(),
                                BigDecimal.ZERO,
                                BigDecimal.ZERO,
                                BigDecimal.ZERO,
                                BigDecimal.ZERO,
                                new ArrayList<>()
                        )
                ));

        // 3️⃣ Generate semua periode (tetap perlu)
        List<Object[]> methodRows = transactionRepository.getLaporanPenjualanMetodePerWaktuRaw(
                clientId, startDate, endDate, customerId, filter
        );
        Map<String, PaymentBreakdown> breakdowns = new HashMap<>();
        for (Object[] row : methodRows) {
            String period = (String) row[0];
            LaporanPenjualanPerWaktuDTO dto = dbMap.computeIfAbsent(
                    period,
                    key -> new LaporanPenjualanPerWaktuDTO(
                            key,
                            BigDecimal.ZERO,
                            BigDecimal.ZERO,
                            0L,
                            BigDecimal.ZERO,
                            BigDecimal.ZERO,
                            BigDecimal.ZERO,
                            BigDecimal.ZERO,
                            new ArrayList<>()
                    )
            );
            addMethodAmount(dto, row[1] == null ? "cash" : row[1].toString(), money(row[4]));
            breakdowns.computeIfAbsent(period, key -> new PaymentBreakdown())
                    .add(toText(row[2]), toText(row[3]), money(row[4]));
        }
        List<String> typeOrder = paymentTypeOrder(clientId);
        breakdowns.forEach((period, breakdown) -> dbMap.get(period).setPayments(breakdown.build(typeOrder)));

        List<String> allPeriods =
                generateAllPeriods(startDate.toLocalDate(), endDate.toLocalDate(), filter);

        // 4️⃣ Gabungkan + isi data kosong
        Map<String, LaporanPenjualanPerWaktuDTO> finalMap =
                new TreeMap<>(Comparator.reverseOrder());

        for (String period : allPeriods) {
            finalMap.put(
                    period,
                    dbMap.getOrDefault(
                            period,
                            new LaporanPenjualanPerWaktuDTO(
                                    period,
                                    BigDecimal.ZERO,
                                    BigDecimal.ZERO,
                                    0L,
                                    BigDecimal.ZERO,
                                    BigDecimal.ZERO,
                                    BigDecimal.ZERO,
                                    BigDecimal.ZERO,
                                    new ArrayList<>()
                            )
                    )
            );
        }

        return new ArrayList<>(finalMap.values());
    }

    private static BigDecimal money(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        return new BigDecimal(value.toString());
    }

    private static void addMethodAmount(
            LaporanPenjualanPerWaktuDTO dto,
            String methodType,
            BigDecimal amount
    ) {
        String type = methodType == null ? "" : methodType.trim().toLowerCase();
        switch (type) {
            case "transfer" -> dto.setTransferAmount(dto.getTransferAmount().add(amount));
            case "qris" -> dto.setQrisAmount(dto.getQrisAmount().add(amount));
            case "credit" -> dto.setCreditAmount(dto.getCreditAmount().add(amount));
            default -> dto.setCashAmount(dto.getCashAmount().add(amount));
        }
    }

    private static void addCustomerMethodAmount(
            LaporanPenjualanPerPelangganDTO dto,
            String methodType,
            BigDecimal amount
    ) {
        String type = methodType == null ? "" : methodType.trim().toLowerCase();
        switch (type) {
            case "transfer" -> dto.setTransferAmount(dto.getTransferAmount().add(amount));
            case "qris" -> dto.setQrisAmount(dto.getQrisAmount().add(amount));
            case "credit" -> dto.setCreditAmount(dto.getCreditAmount().add(amount));
            default -> dto.setCashAmount(dto.getCashAmount().add(amount));
        }
    }

    private static void addProductMethodAmount(
            LaporanPenjualanPerBarangDTO dto,
            String methodType,
            BigDecimal amount
    ) {
        String type = methodType == null ? "" : methodType.trim().toLowerCase();
        switch (type) {
            case "transfer" -> dto.setTransferAmount(dto.getTransferAmount().add(amount));
            case "qris" -> dto.setQrisAmount(dto.getQrisAmount().add(amount));
            case "credit" -> dto.setCreditAmount(dto.getCreditAmount().add(amount));
            default -> dto.setCashAmount(dto.getCashAmount().add(amount));
        }
    }

    public List<LaporanPembelianPerWaktuDTO> getLaporanPengeluaranDataByPeriode(
            Long clientId,
            LocalDateTime startDate,
            LocalDateTime endDate,
            Long supplierId,
            String filterOptions
    ) {
        // 1️⃣ Ambil data dari repository
        List<PurchasingEntity> purchasingData;
        if (supplierId == null) {
            purchasingData = purchasingRepository
                    .findAllByClientEntity_ClientIdAndPurchasingDetailEntitiesIsNotNullAndDeletedAtIsNullAndPoDateBetweenOrderByPurchasingIdDesc(
                            clientId, startDate, endDate);
        } else {
            purchasingData = purchasingRepository
                    .findAllByClientEntity_ClientIdAndSupplierEntity_SupplierIdAndPurchasingDetailEntitiesIsNotNullAndDeletedAtIsNullAndPoDateBetweenOrderByPurchasingIdDesc(
                            clientId, supplierId, startDate, endDate);
        }

        // 2️⃣ Tentukan format periode (harian / bulanan / tahunan)
        DateTimeFormatter formatter = switch (filterOptions != null ? filterOptions.toLowerCase() : "") {
            case "year" -> DateTimeFormatter.ofPattern("yyyy");
            case "month" -> DateTimeFormatter.ofPattern("yyyy-MM");
            default -> DateTimeFormatter.ofPattern("yyyy-MM-dd");
        };

        // 3️⃣ Generate semua periode agar hasil tetap lengkap (termasuk yg kosong)
        List<String> allPeriods = generateAllPeriods(startDate.toLocalDate(), endDate.toLocalDate(), filterOptions);

        // 4️⃣ Group berdasarkan periode (pakai totalPrice langsung dari PurchasingEntity)
        Map<String, LaporanPembelianPerWaktuDTO> groupedMap = purchasingData.stream()
                .map(trx -> {
                    BigDecimal totalPembelian = trx.getTotalPrice() != null ? trx.getTotalPrice() : BigDecimal.ZERO;
                    String period = trx.getPoDate().format(formatter);
                    return Map.entry(period, new LaporanPembelianPerWaktuDTO(period, totalPembelian));
                })
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        Map.Entry::getValue,
                        (existing, incoming) -> {
                            BigDecimal newTotal = existing.getTotalHargaPembelian()
                                    .add(incoming.getTotalHargaPembelian());
                            return new LaporanPembelianPerWaktuDTO(existing.getPeriod(), newTotal);
                        }
                ));

        // 5️⃣ Pastikan semua periode ada di hasil akhir (termasuk nol)
        Map<String, LaporanPembelianPerWaktuDTO> finalMap = new TreeMap<>(Collections.reverseOrder());
        for (String period : allPeriods) {
            LaporanPembelianPerWaktuDTO data = groupedMap.getOrDefault(
                    period,
                    new LaporanPembelianPerWaktuDTO(period, BigDecimal.ZERO)
            );
            finalMap.put(period, data);
        }

        // 7️⃣ Return hasil laporan
        return new ArrayList<>(finalMap.values());
    }

    public List<LaporanPenjualanPerPelangganDTO> getLaporanPenjualanDataByCustomer(
            Long clientId,
            LocalDateTime startDate,
            LocalDateTime endDate
    ) {
        List<Object[]> rows =
                transactionRepository.getLaporanPenjualanRaw(
                        clientId, startDate, endDate
                );
        Map<Long, BigDecimal> unpaidByCustomer = new HashMap<>();
        for (Object[] unpaid : transactionRepository.sumUnpaidTotalByCustomer(
                clientId, startDate, endDate
        )) {
            unpaidByCustomer.put(toLongOrNull(unpaid[0]), toBigDecimal(unpaid[1]));
        }

        List<LaporanPenjualanPerPelangganDTO> result = new ArrayList<>(rows.size());

        for (Object[] row : rows) {
            Long customerId = toLongOrNull(row[0]);
            result.add(new LaporanPenjualanPerPelangganDTO(
                    customerId,
                    (String) row[1],
                    toBigDecimal(row[2]),
                    toBigDecimal(row[3]),
                    toLong(row[4]),
                    toLong(row[5]),
                    unpaidByCustomer.getOrDefault(customerId, BigDecimal.ZERO),
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    new ArrayList<>()
            ));
        }

        Map<Long, LaporanPenjualanPerPelangganDTO> byCustomer = new HashMap<>();
        for (LaporanPenjualanPerPelangganDTO dto : result) {
            byCustomer.put(dto.getCustomerId(), dto);
        }
        Map<Long, PaymentBreakdown> breakdowns = new HashMap<>();
        for (Object[] methodRow : transactionRepository.getLaporanPenjualanMetodePerPelangganRaw(
                clientId, startDate, endDate
        )) {
            LaporanPenjualanPerPelangganDTO dto = byCustomer.get(toLongOrNull(methodRow[0]));
            if (dto == null) {
                continue;
            }
            addCustomerMethodAmount(
                    dto,
                    methodRow[1] == null ? "cash" : methodRow[1].toString(),
                    money(methodRow[4])
            );
            breakdowns.computeIfAbsent(dto.getCustomerId(), key -> new PaymentBreakdown())
                    .add(toText(methodRow[2]), toText(methodRow[3]), money(methodRow[4]));
        }
        List<String> typeOrder = paymentTypeOrder(clientId);
        breakdowns.forEach((customerId, breakdown) ->
                byCustomer.get(customerId).setPayments(breakdown.build(typeOrder)));

        return result;
    }

    public List<LaporanPelangganTransaksiDTO> getTransaksiPelanggan(
            Long clientId,
            Long customerId,
            LocalDateTime startDate,
            LocalDateTime endDate
    ) {
        return transactionRepository
                .findCustomerTransactions(clientId, customerId, startDate, endDate)
                .stream()
                .map(transaction -> new LaporanPelangganTransaksiDTO(
                        transaction.getCreatedAt(),
                        transaction.getTransactionNumber(),
                        transaction.getTotalPrice() == null
                                ? BigDecimal.ZERO
                                : transaction.getTotalPrice(),
                        transaction.isPaid()
                ))
                .toList();
    }

    private static Long toLongOrNull(Object value) {
        if (value == null) {
            return null;
        }

        return toLong(value);
    }

    public List<LaporanPenjualanPerBarangDTO> getLaporanPenjualanPerBarang(
            Long clientId,
            LocalDateTime startDate,
            LocalDateTime endDate,
            Long supplierId,
            String q,
            String sort,
            String dir
    ) {
        if (supplierId != null && findClientSupplier(clientId, supplierId) == null) {
            return List.of();
        }

        List<Object[]> raw = transactionDetailRepository.findPenjualanPerBarang(
                clientId,
                startDate,
                endDate,
                supplierId
        );
        List<LaporanPenjualanPerBarangDTO> rows = new ArrayList<>(raw.size());

        for (Object[] row : raw) {
            rows.add(new LaporanPenjualanPerBarangDTO(
                    toLong(row[0]),
                    toText(row[1]),
                    toText(row[2]),
                    toText(row[3]),
                    toLong(row[4]),
                    toBigDecimal(row[5]),
                    toBigDecimal(row[6]),
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    new ArrayList<>()
            ));
        }

        Map<Long, LaporanPenjualanPerBarangDTO> byProduct = new HashMap<>();
        for (LaporanPenjualanPerBarangDTO dto : rows) {
            byProduct.put(dto.getProductId(), dto);
        }
        Map<Long, PaymentBreakdown> breakdowns = new HashMap<>();
        for (Object[] methodRow : transactionDetailRepository.findPenjualanMetodePerBarang(
                clientId, startDate, endDate, supplierId
        )) {
            LaporanPenjualanPerBarangDTO dto = byProduct.get(toLong(methodRow[0]));
            if (dto == null) {
                continue;
            }
            BigDecimal amount = money(methodRow[4]).setScale(0, RoundingMode.HALF_UP);
            addProductMethodAmount(
                    dto,
                    methodRow[1] == null ? "cash" : methodRow[1].toString(),
                    amount
            );
            breakdowns.computeIfAbsent(dto.getProductId(), key -> new PaymentBreakdown())
                    .add(toText(methodRow[2]), toText(methodRow[3]), amount);
        }
        List<String> typeOrder = paymentTypeOrder(clientId);
        breakdowns.forEach((productId, breakdown) ->
                byProduct.get(productId).setPayments(breakdown.build(typeOrder)));

        return LaporanPenjualanBarangView.apply(rows, q, sort, dir);
    }

    public String resolveBarangSupplierName(Long clientId, Long supplierId) {
        if (supplierId == null) {
            return null;
        }

        SupplierEntity supplier = findClientSupplier(clientId, supplierId);
        if (supplier == null || supplier.getSupplierName() == null) {
            return null;
        }

        return supplier.getSupplierName();
    }

    public LaporanPendapatanBarangDetailDTO getLaporanPenjualanBarangDetail(
            Long clientId,
            Long productId,
            LocalDateTime startDate,
            LocalDateTime endDate,
            String filterOptions,
            String role,
            String accountName
    ) {
        ProductLabel label = resolveProductLabel(clientId, productId);
        if (label == null) {
            return null;
        }

        String filter = LaporanPenjualanBarangView.normalizeFilter(filterOptions);
        List<Object[]> raw = transactionDetailRepository.findPenjualanBarangPerWaktu(
                clientId,
                productId,
                startDate,
                endDate,
                filter
        );
        Map<String, LaporanPenjualanBarangBucketDTO> found = new HashMap<>();

        for (Object[] row : raw) {
            String period = toText(row[0]);
            found.put(period, new LaporanPenjualanBarangBucketDTO(
                    period,
                    toLong(row[1]),
                    toBigDecimal(row[2]),
                    toBigDecimal(row[3])
            ));
        }

        List<LaporanPenjualanBarangBucketDTO> buckets = LaporanPenjualanBarangView.fillBuckets(
                startDate.toLocalDate(),
                endDate.toLocalDate(),
                filter,
                found
        );

        return new LaporanPendapatanBarangDetailDTO(
                productId,
                label.productName,
                label.supplierName,
                buckets,
                sumQtyBuckets(buckets),
                sumKotorBuckets(buckets),
                sumBersihBuckets(buckets),
                startDate.toLocalDate().toString(),
                endDate.toLocalDate().toString(),
                filter,
                role,
                accountName
        );
    }

    private SupplierEntity findClientSupplier(Long clientId, Long supplierId) {
        return supplierRepository
                .findFirstBySupplierIdAndClientEntity_ClientId(supplierId, clientId)
                .orElse(null);
    }

    private ProductLabel resolveProductLabel(Long clientId, Long productId) {
        Optional<ProductEntity> product = productRepository.findByProductIdAndClientId(productId, clientId);
        if (product.isPresent()) {
            ProductEntity entity = product.get();
            String name = firstNonBlank(entity.getFullName(), entity.getShortName(), "Tanpa nama");
            String supplierName = "";
            if (entity.getSupplierEntity() != null && entity.getSupplierEntity().getSupplierName() != null) {
                supplierName = entity.getSupplierEntity().getSupplierName();
            }
            return new ProductLabel(name, supplierName);
        }

        List<String> labels = transactionDetailRepository.findSoldProductLabel(clientId, productId);
        if (labels.isEmpty() || labels.get(0) == null || labels.get(0).isBlank()) {
            return null;
        }

        return new ProductLabel(labels.get(0), "");
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }

        return "Tanpa nama";
    }

    private static Long sumQtyBuckets(List<LaporanPenjualanBarangBucketDTO> buckets) {
        long total = 0L;
        for (LaporanPenjualanBarangBucketDTO bucket : buckets) {
            total += bucket.getQty() == null ? 0L : bucket.getQty();
        }
        return total;
    }

    private static BigDecimal sumKotorBuckets(List<LaporanPenjualanBarangBucketDTO> buckets) {
        BigDecimal total = BigDecimal.ZERO;
        for (LaporanPenjualanBarangBucketDTO bucket : buckets) {
            total = total.add(bucket.getTotalHargaPenjualan() == null
                    ? BigDecimal.ZERO
                    : bucket.getTotalHargaPenjualan());
        }
        return total;
    }

    private static BigDecimal sumBersihBuckets(List<LaporanPenjualanBarangBucketDTO> buckets) {
        BigDecimal total = BigDecimal.ZERO;
        for (LaporanPenjualanBarangBucketDTO bucket : buckets) {
            total = total.add(bucket.getLabaPenjualan() == null
                    ? BigDecimal.ZERO
                    : bucket.getLabaPenjualan());
        }
        return total;
    }

    private static Long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }

        return 0L;
    }

    private static BigDecimal toBigDecimal(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }

        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.longValue());
        }

        return BigDecimal.ZERO;
    }

    private static String toText(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private record ProductLabel(String productName, String supplierName) {
    }

    public List<LaporanPembelianPerPelangganDTO> getLaporanPembelianDataByCustomer(
            Long clientId,
            LocalDateTime startDate,
            LocalDateTime endDate
    ) {
        // Ambil semua data purchasing milik client dalam rentang tanggal
        List<PurchasingEntity> purchasingData = purchasingRepository
                .findAllByClientEntity_ClientIdAndPurchasingDetailEntitiesIsNotNullAndDeletedAtIsNullAndPoDateBetweenOrderByPurchasingIdDesc(
                        clientId, startDate, endDate
                );

        // Group by supplier dan jumlahkan totalPrice
        Map<String, LaporanPembelianPerPelangganDTO> groupedByCustomer = purchasingData.stream()
                .filter(trx -> trx.getSupplierEntity() != null)
                .collect(Collectors.toMap(
                        trx -> trx.getSupplierEntity().getSupplierName(),
                        trx -> new LaporanPembelianPerPelangganDTO(
                                trx.getSupplierEntity().getSupplierName(),
                                trx.getTotalPrice() != null ? trx.getTotalPrice() : BigDecimal.ZERO
                        ),
                        (existing, incoming) -> new LaporanPembelianPerPelangganDTO(
                                existing.getSupplierName(),
                                existing.getTotalHargaPembelian().add(incoming.getTotalHargaPembelian())
                        )
                ));

        // Urutkan hasil berdasarkan nama supplier
        return groupedByCustomer.values().stream()
                .sorted(Comparator.comparing(LaporanPembelianPerPelangganDTO::getSupplierName))
                .collect(Collectors.toList());
    }


    private List<String> generateAllPeriods(LocalDate startDate, LocalDate endDate, String filterOptions) {
        List<String> periods = new ArrayList<>();
        DateTimeFormatter formatter;

        switch (filterOptions != null ? filterOptions.toLowerCase() : "") {
            case "year":
                formatter = DateTimeFormatter.ofPattern("yyyy");
                Year startYear = Year.from(startDate);
                Year endYear = Year.from(endDate);
                for (Year year = startYear; !year.isAfter(endYear); year = year.plusYears(1)) {
                    periods.add(year.toString());
                }
                break;

            case "month":
                formatter = DateTimeFormatter.ofPattern("yyyy-MM");
                YearMonth startMonth = YearMonth.from(startDate);
                YearMonth endMonth = YearMonth.from(endDate);
                for (YearMonth ym = startMonth; !ym.isAfter(endMonth); ym = ym.plusMonths(1)) {
                    periods.add(ym.format(formatter));
                }
                break;

            default: // day
                formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");
                for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {
                    periods.add(date.format(formatter));
                }
                break;
        }

        return periods;
    }

    @SuppressWarnings("deprecation")
public void exportLaporanNilaiPersediaanStream(
            Long clientId,
            Long categoryId,
            String categoryName,
            String supplierId,
            String supplierName,
            String q,
            OutputStream outputStream) {
        Document document = new Document(PageSize.A4.rotate(), 20, 20, 20, 20);
        List<Object> args = new ArrayList<>(List.of(clientId));
        String sql = "SELECT p.short_name, p.full_name, p.stock, p.supplier_price, " +
                "COALESCE(pp.price, 0) AS harga_jual " +
                "FROM product p " +
                "LEFT JOIN (" +
                "    SELECT DISTINCT ON (product_id) product_id, price " +
                "    FROM product_prices " +
                "    WHERE deleted_at IS NULL " +
                "    ORDER BY product_id, product_prices_id" +
                ") pp ON pp.product_id = p.product_id " +
                "WHERE p.client_id = ? " +
                "AND p.deleted_at IS NULL " +
                "AND EXISTS (SELECT 1 FROM product_prices ep WHERE ep.product_id = p.product_id) " +
                searchFilter(q, args) +
                categoryFilter(clientId, categoryId, args) +
                supplierFilter(supplierId, args) +
                "ORDER BY p.full_name ASC";

        try {
            //Get total asset
            BigDecimal totalAsset = sumInventoryValue(clientId, categoryId, supplierId, q);

            PdfWriter writer = PdfWriter.getInstance(document, outputStream);
            writer.setFullCompression();
            document.open();

            // Title
            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14);
            Paragraph title = new Paragraph("Laporan Nilai Persediaan Barang", titleFont);
            title.setAlignment(Element.ALIGN_CENTER);
            document.add(title);

            if (categoryName != null && !categoryName.isBlank()) {
                Paragraph categoryInfo = new Paragraph("Kategori : " + categoryName);
                categoryInfo.setAlignment(Element.ALIGN_CENTER);
                document.add(categoryInfo);
            }

            if (supplierName != null && !supplierName.isBlank()) {
                Paragraph supplierInfo = new Paragraph("Supplier : " + supplierName);
                supplierInfo.setAlignment(Element.ALIGN_CENTER);
                document.add(supplierInfo);
            }

            Paragraph clientInfo = new Paragraph("Total Nilai Barang : " + formatRupiah(totalAsset));
            clientInfo.setAlignment(Element.ALIGN_CENTER);
            document.add(clientInfo);
            document.add(Chunk.NEWLINE);

            // Table structure
            float[] columnWidths = {3, 5, 1, 2, 2, 2};
            String[] headers = {"Kode", "Nama Barang", "Stock", "Harga Beli", "Harga Jual", "Total Nilai"};
            Font headerFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10);

            // Create header table
            PdfPTable headerTable = new PdfPTable(6);
            headerTable.setWidthPercentage(100);
            headerTable.setWidths(columnWidths);

            for (String header : headers) {
                PdfPCell cell = createCell(header, headerFont, Element.ALIGN_CENTER, LIGHT_GRAY);
                headerTable.addCell(cell);
            }

            document.add(headerTable);

            // Data table
            PdfPTable dataTable = new PdfPTable(6);
            dataTable.setWidthPercentage(100);
            dataTable.setWidths(columnWidths);

            final int FLUSH_INTERVAL = 200;
            final int[] counter = {0};

            jdbcTemplate.query(sql, args.toArray(), (ResultSet rs) -> {
                try {
                    String kode = rs.getString("short_name");
                    String nama = rs.getString("full_name");
                    int stock = rs.getInt("stock");
                    BigDecimal hargaBeli = rs.getBigDecimal("supplier_price");
                    BigDecimal hargaJual = rs.getBigDecimal("harga_jual");
                    BigDecimal totalNilai = hargaBeli.multiply(BigDecimal.valueOf(stock));

                    dataTable.addCell(createCell(kode, Element.ALIGN_LEFT));
                    dataTable.addCell(createCell(nama, Element.ALIGN_LEFT));
                    dataTable.addCell(createCell(String.valueOf(stock), Element.ALIGN_CENTER));
                    dataTable.addCell(createCell(formatRupiah(hargaBeli), Element.ALIGN_LEFT));
                    dataTable.addCell(createCell(formatRupiah(hargaJual), Element.ALIGN_LEFT));
                    dataTable.addCell(createCell(formatRupiah(totalNilai), Element.ALIGN_LEFT));

                    counter[0]++;
                    if (counter[0] % FLUSH_INTERVAL == 0) {
                        document.add(dataTable);
                        dataTable.flushContent();
                        writer.flush();
                    }
                } catch (Exception e) {
                    throw new RuntimeException("Error saat tulis PDF baris: " + e.getMessage(), e);
                }
            });

            // Add remaining rows
            if (counter[0] % FLUSH_INTERVAL != 0) {
                document.add(dataTable);
            }

            document.close();
            writer.flush();

        } catch (Exception e) {
            throw new RuntimeException("Gagal generate PDF streaming", e);
        }
    }

    private PdfPCell createCell(String content, int alignment) {
        return createCell(content, FontFactory.getFont(FontFactory.HELVETICA, 10), alignment, null);
    }

    private PdfPCell createCell(String content, Font font, int alignment, Color bgColor) {
        PdfPCell cell = new PdfPCell(new Phrase(content, font));
        cell.setHorizontalAlignment(alignment);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        if (bgColor != null) {
            cell.setBackgroundColor(bgColor);
        }
        return cell;
    }

    private String formatRupiah(BigDecimal value) {
        return String.format("Rp %,.0f", value).replace(",", ".");
    }
}
