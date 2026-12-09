package com.gapbunsushi.api.infra.google;

public class UpstreamPlacesException extends RuntimeException {
    public UpstreamPlacesException(String message, Throwable cause) {
        super(message, cause);
    }
}
