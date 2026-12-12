package com.vendora.catalog.service;

import com.vendora.catalog.dto.OptionGroupDto;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class OptionGroupService {

    @Transactional(readOnly = true)
    public List<OptionGroupDto> of(long companyId, long productId) {
        return List.of();
    }
}
