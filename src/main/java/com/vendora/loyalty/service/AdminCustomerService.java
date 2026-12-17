package com.vendora.loyalty.service;

import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import com.vendora.common.response.CursorResponse;
import com.vendora.common.response.TimeCursor;
import com.vendora.common.search.HistoryQuery;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.loyalty.dto.CustomerDetail;
import com.vendora.loyalty.dto.CustomerRow;
import com.vendora.loyalty.dto.PointRow;
import com.vendora.loyalty.repository.CustomerQueries;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// The member pages of the back office (design ITER6 §6.1, §9.1). The shop admin sees and searches everything; an
// employee sees every member with the phone and email masked and finds a phone only by its last 4 digits or as a
// whole, an email only as a whole (the I4-S rule), so the list cannot be used to guess the hidden digits. The
// controller limits CU2-CU4 to the shop admin; companyId is the current tenant and is in every query.
@Service
@Transactional(readOnly = true)
public class AdminCustomerService {

    public static final int PAGE_SIZE = 20;
    private static final String ADMIN = "ADMIN_COMPANY";

    private final CustomerQueries queries;
    private final PointsLedger ledger;
    private final AuditLogService audit;

    public AdminCustomerService(CustomerQueries queries, PointsLedger ledger, AuditLogService audit) {
        this.queries = queries;
        this.ledger = ledger;
        this.audit = audit;
    }

    // CU1. q empty: every member, newest first.
    public CursorResponse<CustomerRow> list(long companyId, CurrentPrincipal staff, String q, String cursor) {
        boolean admin = ADMIN.equals(staff.role());
        HistoryQuery.Search search = HistoryQuery.search(q, admin);
        List<CustomerRow> rows = queries.page(companyId, search, TimeCursor.decode(cursor), PAGE_SIZE + 1).stream()
                .map(r -> admin ? r : r.masked())
                .toList();
        return TimeCursor.page(rows, PAGE_SIZE, last -> new TimeCursor(last.createdAt(), last.id()));
    }

    // CU2.
    public CustomerDetail detail(long companyId, long customerId) {
        CustomerQueries.Detail d = queries.detail(companyId, customerId).orElseThrow(AdminCustomerService::notFound);
        CustomerRow r = d.row();
        return new CustomerDetail(
                r.id(),
                r.displayName(),
                r.phone(),
                r.email(),
                r.pointsBalance(),
                r.status(),
                r.createdAt(),
                r.lastLoginAt(),
                d.locale(),
                page(companyId, customerId, null));
    }

    // CU3.
    public CursorResponse<PointRow> history(long companyId, long customerId, String cursor) {
        TimeCursor after = TimeCursor.decode(cursor);
        queries.detail(companyId, customerId).orElseThrow(AdminCustomerService::notFound);
        return page(companyId, customerId, after);
    }

    // CU4. PointsLedger locks the member's row, refuses to go below 0 (ER-005-006) and writes an ADJUST row with
    // the staff id. The note is in the audit detail; the phone and email are not.
    @Transactional
    public CustomerDetail adjust(long companyId, CurrentPrincipal staff, long customerId, int points, String note) {
        if (points == 0) {
            throw new InvalidFieldsException(List.of(new InvalidField("points", "Range", "validation.points.range")));
        }
        int balance = ledger.adjust(companyId, customerId, points, note, staff.id());
        audit.record(
                AuditAction.POINTS_ADJUSTED,
                companyId,
                "CUSTOMER",
                customerId,
                Map.of("customerId", customerId, "points", points, "balanceAfter", balance, "note", note));
        return detail(companyId, customerId);
    }

    private CursorResponse<PointRow> page(long companyId, long customerId, TimeCursor after) {
        List<PointRow> rows = queries.history(companyId, customerId, after, PAGE_SIZE + 1);
        return TimeCursor.page(rows, PAGE_SIZE, last -> new TimeCursor(last.createdAt(), last.id()));
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND);
    }
}
