package com.vendora.company.dto;

// Design ITER5 §4.1 (ST1, ST2). paperWidth: 58 or 80 (mm). footer: null when the shop has none. The validation of a
// PUT (ST2) is added with the endpoint in I5-C.
public record ReceiptSettingsDto(Integer paperWidth, String footer, Boolean ticketShowPrice) {}
