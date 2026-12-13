package com.vendora.common.event;

import java.util.UUID;

// Published inside the registration transaction when the device already had a guest cookie (BR-U7).
public record CustomerRegistered(long companyId, long customerId, UUID guestId) {}
