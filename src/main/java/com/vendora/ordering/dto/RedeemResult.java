package com.vendora.ordering.dto;

// CP3, CP4 (design ITER6 §11): the bill after the change and what may be redeemed now.
public record RedeemResult(BillView bill, RedeemInfo points) {}
