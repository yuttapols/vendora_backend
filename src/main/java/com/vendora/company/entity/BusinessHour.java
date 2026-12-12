package com.vendora.company.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.LocalTime;

// No @TenantId (part of the key): always load by the caller's companyId.
@Entity
@Table(name = "business_hours")
@IdClass(BusinessHour.Key.class)
public class BusinessHour {

    public record Key(Long companyId, short dayOfWeek) {}

    @Id
    @Column(name = "company_id")
    private Long companyId;

    @Id
    @Column(name = "day_of_week")
    private short dayOfWeek;

    @Column(name = "is_closed", nullable = false)
    private boolean closed;

    @Column(name = "open_time")
    private LocalTime open;

    @Column(name = "close_time")
    private LocalTime close;

    protected BusinessHour() {}

    public BusinessHour(long companyId, int dayOfWeek, boolean closed, LocalTime open, LocalTime close) {
        this.companyId = companyId;
        this.dayOfWeek = (short) dayOfWeek;
        this.closed = closed;
        this.open = open;
        this.close = close;
    }

    public short getDayOfWeek() {
        return dayOfWeek;
    }

    public boolean isClosed() {
        return closed;
    }

    public LocalTime getOpen() {
        return open;
    }

    public LocalTime getClose() {
        return close;
    }
}
