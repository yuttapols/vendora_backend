package com.vendora.company.dto;

import com.vendora.company.service.Capability;
import java.util.Set;

public record CompanyAccessDto(
        CompanySummaryDto summary,
        Set<Capability> capabilities,
        boolean employeeCanAdjustStock,
        boolean employeeCanViewReports) {}
