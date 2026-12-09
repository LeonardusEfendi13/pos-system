package com.pos.posApps.Entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDate;

@Entity
@Data
@Table(name = "retur_counter")
public class ReturCounterEntity {

    @Id
    @Column(name = "counter_date")
    private LocalDate counterDate;

    @Column(name = "last_counter", nullable = false)
    private Long lastCounter;
}
