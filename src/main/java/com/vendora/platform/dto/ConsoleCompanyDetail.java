package com.vendora.platform.dto;

import com.vendora.company.dto.CompanyAdminDto;
import com.vendora.staff.dto.StaffDto;
import java.util.List;

// sales30dSatang stays null until reports arrive (Iteration 5).
public record ConsoleCompanyDetail(CompanyAdminDto company, List<StaffDto> staff, Long sales30dSatang) {}
