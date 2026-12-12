package com.vendora.company.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalTime;

// dayOfWeek: 1 = Monday ... 7 = Sunday. close before open means past midnight.
// Checked in CompanySettingsService because the request body is a plain array.
public record BusinessHourDto(
        Integer dayOfWeek,
        Boolean closed,
        @JsonFormat(pattern = "HH:mm") LocalTime open,
        @JsonFormat(pattern = "HH:mm") LocalTime close) {}
