package com.vendora.company.mapper;

import com.vendora.company.dto.BusinessHourDto;
import com.vendora.company.dto.CompanyAdminDto;
import com.vendora.company.dto.PaymentSettingsDto;
import com.vendora.company.dto.ProfileDto;
import com.vendora.company.dto.ThemeDto;
import com.vendora.company.entity.BusinessHour;
import com.vendora.company.entity.Company;
import com.vendora.company.entity.CompanyPaymentSettings;
import com.vendora.company.entity.ThemePreset;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper
public interface CompanySettingsMapper {

    ProfileDto toProfile(Company company);

    @Mapping(target = "preset", source = "themePreset")
    @Mapping(target = "primaryHex", source = "themePrimaryHex")
    ThemeDto toTheme(Company company);

    PaymentSettingsDto toPayment(CompanyPaymentSettings settings);

    BusinessHourDto toHour(BusinessHour hour);

    CompanyAdminDto toAdmin(Company company);

    default String presetValue(ThemePreset preset) {
        return preset.dbValue();
    }
}
