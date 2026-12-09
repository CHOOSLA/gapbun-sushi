package com.gapbunsushi.api.domain.repository;

import com.gapbunsushi.api.domain.entity.SyncedGridCellEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SyncedGridCellRepository extends JpaRepository<SyncedGridCellEntity, String> {
}
