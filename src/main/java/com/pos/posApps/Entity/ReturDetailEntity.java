package com.pos.posApps.Entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.ToString;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Entity
@Data
@ToString(exclude = "returEntity")
@Table(name = "retur_detail")
public class ReturDetailEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "retur_detail_seq")
    @SequenceGenerator(name = "retur_detail_seq", sequenceName = "retur_detail_sequences", allocationSize = 1)
    @Column(name = "retur_detail_id")
    private Long returDetailId;

    @ManyToOne
    @JoinColumn(name = "retur_id")
    private ReturEntity returEntity;

    @Column(name = "product_id")
    private Long productId;

    @Column(name = "short_name")
    private String shortName;

    @Column(name = "full_name")
    private String fullName;

    @Column(name = "qty")
    private Long qty;

    @Column(name = "reason")
    private String reason;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;
}
