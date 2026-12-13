package com.vendora.company.service;

import java.time.ZoneId;
import java.util.List;

// What ordering and payment may know about a shop. enabledMethods: CASH, PROMPTPAY, BANK_TRANSFER.
public record OrderingShop(
        long companyId,
        String name,
        String nameEn,
        String slug,
        ZoneId zone,
        String queuePrefix,
        boolean tableOrderRequiresOpenBill,
        List<String> enabledMethods,
        boolean slipUploadEnabled) {}
