package com.pos.posApps.Entity;

import com.pos.posApps.DTO.Enum.PriceHistorySource;
import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Full price snapshot of a product. The newest row that is not voided is the active price. */
@Entity
@Data
@Table(name = "product_price_history")
public class ProductPriceHistoryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "product_price_history_seq")
    @SequenceGenerator(name = "product_price_history_seq", sequenceName = "product_price_history_sequences", allocationSize = 1)
    @Column(name = "history_id")
    private Long historyId;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "purchasing_id")
    private Long purchasingId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false)
    private PriceHistorySource source;

    @Column(name = "supplier_price")
    private BigDecimal supplierPrice;

    @Column(name = "harga_jual_1")
    private BigDecimal hargaJual1;

    @Column(name = "mark_up_1")
    private BigDecimal markUp1;

    @Column(name = "harga_jual_2")
    private BigDecimal hargaJual2;

    @Column(name = "mark_up_2")
    private BigDecimal markUp2;

    @Column(name = "harga_jual_3")
    private BigDecimal hargaJual3;

    @Column(name = "mark_up_3")
    private BigDecimal markUp3;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "voided_at")
    private LocalDateTime voidedAt;
}
