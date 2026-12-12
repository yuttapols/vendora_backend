package com.vendora.loyalty.model;

// Read model other modules get instead of the Customer entity.
public record CustomerAccount(
        long id,
        long companyId,
        String phone,
        String email,
        String passwordHash,
        String displayName,
        String locale,
        int pointsBalance,
        boolean active,
        int tokenVersion) {

    @Override
    public String toString() {
        return "CustomerAccount[id=" + id + ", active=" + active + "]";
    }
}
