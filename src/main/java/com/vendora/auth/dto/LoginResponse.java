package com.vendora.auth.dto;

// refreshToken is only filled for native clients; browsers get the HttpOnly cookie.
public record LoginResponse(String accessToken, long expiresIn, StaffUserDto user, String refreshToken) {}
