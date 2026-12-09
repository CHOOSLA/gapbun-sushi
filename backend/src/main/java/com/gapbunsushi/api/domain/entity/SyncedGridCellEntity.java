package com.gapbunsushi.api.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "synced_grid_cells")
public class SyncedGridCellEntity {

    @Id
    @Column(name = "grid_key", nullable = false, length = 96)
    private String gridKey;

    @Column(name = "synced_at", nullable = false)
    private Instant syncedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected SyncedGridCellEntity() {
    }

    public SyncedGridCellEntity(String gridKey, Instant syncedAt, Instant expiresAt) {
        this.gridKey = gridKey;
        this.syncedAt = syncedAt;
        this.expiresAt = expiresAt;
    }

    public String getGridKey() {
        return gridKey;
    }

    public Instant getSyncedAt() {
        return syncedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public boolean isValidAt(Instant now) {
        return expiresAt != null && expiresAt.isAfter(now);
    }

    public void refresh(Instant syncedAt, Instant expiresAt) {
        this.syncedAt = syncedAt;
        this.expiresAt = expiresAt;
    }
}
