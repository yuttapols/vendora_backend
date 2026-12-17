package com.vendora.loyalty.model;

// Design ITER6 §1: what other modules may know about a member. phone is personal data: the caller masks it for an
// EMPLOYEE (design §2 rule 5) and never logs it.
public record Member(long id, String displayName, String phone, boolean active, int pointsBalance) {

    @Override
    public String toString() {
        return "Member[id=" + id + ", active=" + active + "]";
    }
}
