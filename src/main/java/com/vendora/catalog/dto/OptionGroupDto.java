package com.vendora.catalog.dto;

import java.util.List;

public record OptionGroupDto(
        long id, String name, String nameEn, int minSelect, int maxSelect, List<OptionDto> options) {}
