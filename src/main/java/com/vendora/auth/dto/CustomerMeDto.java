package com.vendora.auth.dto;

public record CustomerMeDto(
        long id, String displayName, String phone, String email, String locale, int pointsBalance) {}
