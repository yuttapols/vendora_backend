package com.vendora.auth.dto;

// refreshToken is only filled for native clients; browsers get it as a cookie.
public record CustomerLoginResponse(String accessToken, long expiresIn, CustomerMeDto customer, String refreshToken) {

    public CustomerLoginResponse withoutRefreshToken() {
        return new CustomerLoginResponse(accessToken, expiresIn, customer, null);
    }

    @Override
    public String toString() {
        return "CustomerLoginResponse[customer=" + customer.id() + "]";
    }
}
