package com.pos.posApps.DTO.Enum.EnumRole;

public enum StatusRetur {
    DISERAHKAN,
    SELESAI,
    DITOLAK,
    BATAL;

    // DISERAHKAN and SELESAI keep the goods out of our stock; DITOLAK and BATAL give them back.
    public boolean holdsStock() {
        return this == DISERAHKAN || this == SELESAI;
    }

    public static StatusRetur parse(String value) {
        if (value == null) {
            return null;
        }
        try {
            return StatusRetur.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
