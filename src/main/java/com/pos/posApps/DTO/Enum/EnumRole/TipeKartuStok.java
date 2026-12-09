package com.pos.posApps.DTO.Enum.EnumRole;

public enum TipeKartuStok {
    PEMBELIAN,
    PENJUALAN,
    PENYESUAIAN,
    KOREKSI_PENJUALAN,
    KOREKSI_PEMBELIAN,
    TRANSFER_STOK,
    KOREKSI_TRANSFER_STOK,
    PRETEL,
    KOREKSI_PRETEL,
    // Appended last: the type is persisted by ordinal, never reorder.
    RETUR
}
