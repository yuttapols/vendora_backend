package com.vendora.company.dto;

public record OnboardingStatusDto(
        boolean profileDone,
        boolean logoDone,
        boolean hoursDone,
        boolean paymentDone,
        boolean themeDone,
        boolean published) {}
