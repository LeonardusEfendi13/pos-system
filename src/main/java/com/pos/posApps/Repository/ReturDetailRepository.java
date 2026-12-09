package com.pos.posApps.Repository;

import com.pos.posApps.Entity.ReturDetailEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ReturDetailRepository extends JpaRepository<ReturDetailEntity, Long> {
    List<ReturDetailEntity> findAllByReturEntity_ReturIdAndDeletedAtIsNullOrderByReturDetailIdAsc(Long returId);
}
