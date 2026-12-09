package com.pos.posApps.Entity;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Data
@Table(name = "retur")
public class ReturEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "retur_seq")
    @SequenceGenerator(name = "retur_seq", sequenceName = "retur_sequences", allocationSize = 1)
    @Column(name = "retur_id")
    private Long returId;

    @Column(name = "retur_number")
    private String returNumber;

    @ManyToOne
    @JoinColumn(name = "client_id")
    private ClientEntity clientEntity;

    @ManyToOne
    @JoinColumn(name = "supplier_id")
    private SupplierEntity supplierEntity;

    @ManyToOne
    @JoinColumn(name = "sales_id")
    private SupplierSalesEntity salesEntity;

    @Column(name = "status_retur")
    private String statusRetur;

    @ManyToOne
    @JoinColumn(name = "created_by")
    private AccountEntity createdBy;

    @ManyToOne
    @JoinColumn(name = "updated_by")
    private AccountEntity updatedBy;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    @OneToMany(mappedBy = "returEntity")
    private List<ReturDetailEntity> returDetailEntities = new ArrayList<>();
}
