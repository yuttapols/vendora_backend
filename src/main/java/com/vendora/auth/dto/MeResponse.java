package com.vendora.auth.dto;

import com.vendora.company.dto.CompanySummaryDto;
import java.util.List;

public record MeResponse(
        StaffUserDto user, CompanySummaryDto company, List<String> capabilities, List<String> permissions) {}
