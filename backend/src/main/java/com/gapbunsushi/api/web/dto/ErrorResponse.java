package com.gapbunsushi.api.web.dto;

public record ErrorResponse(
        String code,
        String message
) {
}
