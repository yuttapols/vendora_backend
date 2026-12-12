package com.vendora.company.service;

import com.vendora.company.entity.ShopType;
import java.util.EnumSet;
import java.util.Set;

public final class Capabilities {

    private Capabilities() {}

    public static Set<Capability> of(ShopType shopType, boolean pointsEnabled) {
        Set<Capability> result = EnumSet.of(
                Capability.STOCK,
                switch (shopType) {
                    case RETAIL_QUEUE -> Capability.QUEUE_ORDERING;
                    case DINE_IN_TABLE -> Capability.TABLE_ORDERING;
                });
        if (pointsEnabled) {
            result.add(Capability.POINTS);
        }
        return result;
    }
}
