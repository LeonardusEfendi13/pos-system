package com.pos.posApps.ControllerRest;

import com.pos.posApps.DTO.Dtos.CreateReturRequest;
import com.pos.posApps.DTO.Dtos.KasirClientDTO;
import com.pos.posApps.DTO.Dtos.ResponseInBoolean;
import com.pos.posApps.DTO.Dtos.ReturBootstrapDTO;
import com.pos.posApps.DTO.Dtos.ReturDTO;
import com.pos.posApps.DTO.Dtos.ReturHistoryPageDTO;
import com.pos.posApps.DTO.Dtos.ReturSaveResponseDTO;
import com.pos.posApps.DTO.Dtos.SupplierDTO;
import com.pos.posApps.DTO.Dtos.SupplierSalesDTO;
import com.pos.posApps.DTO.Enum.EnumRole.StatusRetur;
import com.pos.posApps.Entity.AccountEntity;
import com.pos.posApps.Entity.SupplierSalesEntity;
import com.pos.posApps.Service.AuthService;
import com.pos.posApps.Service.ClientService;
import com.pos.posApps.Service.ReturService;
import com.pos.posApps.Service.SupplierService;
import jakarta.servlet.http.HttpSession;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.pos.posApps.Constants.Constant.authSessionKey;
import static org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR;
import static org.springframework.http.HttpStatus.UNAUTHORIZED;

@RestController
@RequestMapping("api/retur")
@AllArgsConstructor
public class RestControllerRetur {
    private static final Set<String> SORTABLE = Set.of(
            "tanggalRetur", "returNumber", "supplierName", "salesName", "statusRetur",
            "totalItem", "jumlahItem");
    // An open range: the history page has no default dates.
    private static final LocalDateTime OPEN_START = LocalDateTime.of(1900, 1, 1, 0, 0);
    private static final LocalDateTime OPEN_END = LocalDateTime.of(2999, 12, 31, 23, 59, 59);

    private AuthService authService;
    private ClientService clientService;
    private SupplierService supplierService;
    private ReturService returService;

    @GetMapping("/bootstrap")
    public ResponseEntity<ReturBootstrapDTO> bootstrap(
            HttpSession session,
            @RequestParam(required = false) Long returId) {
        AccountEntity account = requireAccount(session);
        if (account == null) {
            return ResponseEntity.status(UNAUTHORIZED).build();
        }
        Long clientId = account.getClientEntity().getClientId();
        var settings = clientService.getClientSettings(clientId);
        KasirClientDTO client = settings == null
                ? new KasirClientDTO("", "", "", "", "")
                : new KasirClientDTO(
                        settings.getName(),
                        settings.getAlamat(),
                        settings.getKota(),
                        settings.getNoTelp(),
                        settings.getCatatan() == null ? "" : settings.getCatatan());

        var supplierEntities = supplierService.getSupplierList(clientId);
        Map<Long, List<SupplierSalesEntity>> salesBySupplier = supplierService.getSalesBySupplierIds(
                supplierEntities.stream().map(s -> s.getSupplierId()).toList());
        List<SupplierDTO> suppliers = supplierEntities.stream()
                .map(s -> new SupplierDTO(
                        s.getSupplierId(),
                        s.getSupplierName(),
                        salesBySupplier.getOrDefault(s.getSupplierId(), List.of()).stream()
                                .map(row -> new SupplierSalesDTO(row.getSalesId(), row.getSalesName(), row.getSalesPhone()))
                                .toList()))
                .toList();

        ReturDTO retur = returId == null ? null : returService.getById(returId, clientId);
        return ResponseEntity.ok(new ReturBootstrapDTO(client, retur, account.getRole().name(), suppliers));
    }

    @PostMapping("/add")
    public ResponseEntity<ReturSaveResponseDTO> add(
            @RequestBody CreateReturRequest req,
            HttpSession session) {
        AccountEntity account = requireAccount(session);
        if (account == null) {
            return ResponseEntity.status(UNAUTHORIZED)
                    .body(new ReturSaveResponseDTO(false, "Harap login ulang", null, null));
        }
        ReturSaveResponseDTO result = returService.create(req, account);
        return result.isStatus()
                ? ResponseEntity.ok(result)
                : ResponseEntity.status(INTERNAL_SERVER_ERROR).body(result);
    }

    @PostMapping("/edit/{returId}")
    public ResponseEntity<ReturSaveResponseDTO> edit(
            @PathVariable("returId") Long returId,
            @RequestBody CreateReturRequest req,
            HttpSession session) {
        AccountEntity account = requireAccount(session);
        if (account == null) {
            return ResponseEntity.status(UNAUTHORIZED)
                    .body(new ReturSaveResponseDTO(false, "Harap login ulang", null, null));
        }
        ReturSaveResponseDTO result = returService.edit(returId, req, account);
        return result.isStatus()
                ? ResponseEntity.ok(result)
                : ResponseEntity.status(INTERNAL_SERVER_ERROR).body(result);
    }

    @GetMapping("/list")
    public ResponseEntity<ReturHistoryPageDTO> list(
            HttpSession session,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String statusRetur,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") Integer page,
            @RequestParam(defaultValue = "50") Integer size,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String dir) {
        AccountEntity account = requireAccount(session);
        if (account == null) {
            return ResponseEntity.status(UNAUTHORIZED).build();
        }

        int safePage = page == null || page < 0 ? 0 : page;
        int safeSize = size == null || size < 1 ? 50 : size;
        LocalDate start = parseDate(startDate);
        LocalDate end = parseDate(endDate);
        StatusRetur status = StatusRetur.parse(statusRetur);

        List<ReturDTO> rows = new ArrayList<>(returService.search(
                account.getClientEntity().getClientId(),
                start == null ? OPEN_START : start.atStartOfDay(),
                end == null ? OPEN_END : end.atTime(23, 59, 59),
                status == null ? null : status.name(),
                q));
        rows.sort(comparator(sort, dir));

        int from = Math.min(safePage * safeSize, rows.size());
        int to = Math.min(from + safeSize, rows.size());
        return ResponseEntity.ok(new ReturHistoryPageDTO(
                new ArrayList<>(rows.subList(from, to)),
                rows.size(),
                safePage,
                safeSize,
                account.getRole().name(),
                account.getName(),
                start == null ? null : start.toString(),
                end == null ? null : end.toString(),
                status == null ? null : status.name()));
    }

    @PostMapping("/update_status/{returId}")
    public ResponseEntity<ResponseInBoolean> updateStatus(
            @PathVariable("returId") Long returId,
            @RequestParam String statusRetur,
            HttpSession session) {
        AccountEntity account = requireAccount(session);
        if (account == null) {
            return ResponseEntity.status(UNAUTHORIZED).body(new ResponseInBoolean(false, "Harap login ulang"));
        }
        ResponseInBoolean result = returService.updateStatus(returId, statusRetur, account);
        return result.isStatus()
                ? ResponseEntity.ok(result)
                : ResponseEntity.status(INTERNAL_SERVER_ERROR).body(result);
    }

    @PostMapping("/delete/{returId}")
    public ResponseEntity<ResponseInBoolean> delete(
            @PathVariable("returId") Long returId,
            HttpSession session) {
        AccountEntity account = requireAccount(session);
        if (account == null) {
            return ResponseEntity.status(UNAUTHORIZED).body(new ResponseInBoolean(false, "Harap login ulang"));
        }
        ResponseInBoolean result = returService.delete(returId, account);
        return result.isStatus()
                ? ResponseEntity.ok(result)
                : ResponseEntity.status(INTERNAL_SERVER_ERROR).body(result);
    }

    private AccountEntity requireAccount(HttpSession session) {
        try {
            String token = (String) session.getAttribute(authSessionKey);
            AccountEntity account = authService.validateToken(token);
            if (account == null || account.getClientEntity() == null
                    || !authService.hasAccessToModifyData(account.getRole())) {
                return null;
            }
            return account;
        } catch (Exception e) {
            return null;
        }
    }

    private static LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (Exception e) {
            return null;
        }
    }

    private static Comparator<ReturDTO> comparator(String sort, String dir) {
        Comparator<ReturDTO> byIdDesc = Comparator.comparing(
                ReturDTO::getId, Comparator.nullsLast(Long::compareTo)).reversed();
        if (sort == null || !SORTABLE.contains(sort)) {
            return byIdDesc;
        }
        Comparator<ReturDTO> comparator = switch (sort) {
            case "tanggalRetur" -> Comparator.comparing(
                    ReturDTO::getTanggalRetur, Comparator.nullsLast(LocalDateTime::compareTo));
            case "returNumber" -> Comparator.comparing(r -> nullToEmpty(r.getReturNumber()), String.CASE_INSENSITIVE_ORDER);
            case "supplierName" -> Comparator.comparing(r -> nullToEmpty(r.getSupplierName()), String.CASE_INSENSITIVE_ORDER);
            case "salesName" -> Comparator.comparing(r -> nullToEmpty(r.getSalesName()), String.CASE_INSENSITIVE_ORDER);
            case "statusRetur" -> Comparator.comparing(r -> nullToEmpty(r.getStatusRetur()), String.CASE_INSENSITIVE_ORDER);
            case "totalItem" -> Comparator.comparingLong(ReturDTO::getTotalItem);
            default -> Comparator.comparingLong(ReturDTO::getJumlahItem);
        };
        return "desc".equalsIgnoreCase(dir) ? comparator.reversed() : comparator;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
