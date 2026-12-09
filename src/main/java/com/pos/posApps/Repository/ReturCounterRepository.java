package com.pos.posApps.Repository;

import com.pos.posApps.Entity.ReturCounterEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Optional;

@Repository
public interface ReturCounterRepository extends JpaRepository<ReturCounterEntity, LocalDate> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM ReturCounterEntity c WHERE c.counterDate = :date")
    Optional<ReturCounterEntity> findByCounterDateForUpdate(@Param("date") LocalDate date);
}
