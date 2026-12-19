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

    /** 이 컬럼이 없던 버전이 저장한 행은 null 이다. */
    @Column(name = "truncated")
    private Boolean truncated;

    protected SyncedGridCellEntity() {
    }

    public SyncedGridCellEntity(String gridKey, Instant syncedAt, Instant expiresAt, boolean truncated) {
        this.gridKey = gridKey;
        this.syncedAt = syncedAt;
        this.expiresAt = expiresAt;
        this.truncated = truncated;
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

    /** 외부 검색이 결과를 다 돌려주지 못해 이 범위에 식당이 더 있을 수 있는지. */
    public boolean isTruncated() {
        return truncated == null || truncated;
    }

    public boolean isValidAt(Instant now) {
        return expiresAt != null && expiresAt.isAfter(now);
    }

    public void refresh(Instant syncedAt, Instant expiresAt, boolean truncated) {
        this.syncedAt = syncedAt;
        this.expiresAt = expiresAt;
        this.truncated = truncated;
    }
}
