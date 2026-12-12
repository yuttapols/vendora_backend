package com.vendora.image.model;

// Serve with Cache-Control: no-store.
public record SlipContent(byte[] bytes, String contentType) {}
