package com.gapbunsushi.api.domain.service;

import java.util.List;

/**
 * 위경도에 고정된 사각 수집 구역. 단계가 하나 깊어질 때마다 가로와 세로가 절반이 된다.
 * 기준 위치가 달라도 같은 구역을 가리키므로 한 번 수집한 구역은 다른 위치에서도 그대로 쓴다.
 */
public record SearchTile(int level, long row, long col) {

    /** 가장 작은 구역의 단계. 텐진에서 한 변이 약 50m 이다. */
    public static final int MAX_LEVEL = 4;
    private static final double LEVEL_ZERO_DEGREES = 0.008;

    public static SearchTile at(double lat, double lng, int level) {
        double size = sizeAt(level);
        return new SearchTile(level, (long) Math.floor(lat / size), (long) Math.floor(lng / size));
    }

    public GeoCalculator.BoundingBox bounds() {
        double size = sizeAt(level);
        return new GeoCalculator.BoundingBox(row * size, (row + 1) * size, col * size, (col + 1) * size);
    }

    public List<SearchTile> split() {
        return List.of(
                new SearchTile(level + 1, row * 2, col * 2),
                new SearchTile(level + 1, row * 2, col * 2 + 1),
                new SearchTile(level + 1, row * 2 + 1, col * 2),
                new SearchTile(level + 1, row * 2 + 1, col * 2 + 1)
        );
    }

    public String key(String moodId) {
        return "tile:" + level + ":" + row + ":" + col + ":" + moodId;
    }

    private static double sizeAt(int level) {
        return LEVEL_ZERO_DEGREES / (1 << level);
    }
}
