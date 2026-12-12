package com.vendora.company;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.company.entity.ShopType;
import com.vendora.company.service.Capabilities;
import com.vendora.company.service.Capability;
import org.junit.jupiter.api.Test;

class CapabilitiesTest {

    @Test
    void retail_hasQueue_dineIn_hasTable_pointsOnlyWhenEnabled() {
        assertThat(Capabilities.of(ShopType.RETAIL_QUEUE, false))
                .containsExactlyInAnyOrder(Capability.QUEUE_ORDERING, Capability.STOCK);
        assertThat(Capabilities.of(ShopType.DINE_IN_TABLE, true))
                .containsExactlyInAnyOrder(Capability.TABLE_ORDERING, Capability.STOCK, Capability.POINTS);
    }
}
