package com.vendora.ordering.dto;

// path holds the QR token; the frontend puts its own origin in front.
public record TableQrDto(long id, String name, Integer seats, String path) {

    @Override
    public String toString() {
        return "TableQrDto[" + id + "]";
    }
}
