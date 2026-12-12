package com.vendora.common.tenant;

import java.util.Optional;

public interface ShopSlugResolver {

    Optional<Long> companyIdOf(String slug);

    void evict(String slug);
}
