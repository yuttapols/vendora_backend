package com.vendora.report.dto;

// Design ITER4 §5.3 R7: days written, bills and net of the rebuilt range.
public record RebuildResult(long days, long bills, long netSatang) {}
