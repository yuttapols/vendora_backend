package com.vendora.payment.service;

import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.ratelimit.ShopPermits;
import com.vendora.common.response.CursorResponse;
import com.vendora.common.response.TimeCursor;
import com.vendora.common.search.HistoryQuery;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.Masking;
import com.vendora.common.tenant.ShopDirectory;
import com.vendora.company.dto.DiscountSettingsDto;
import com.vendora.company.service.CompanySettingsService;
import com.vendora.image.model.SlipContent;
import com.vendora.image.service.ImageService;
import com.vendora.loyalty.service.MemberLookup;
import com.vendora.ordering.dto.AdminBillView;
import com.vendora.ordering.service.BillAccess;
import com.vendora.payment.dto.AdminBill;
import com.vendora.payment.dto.AdminPaymentRow;
import com.vendora.payment.repository.AdminPaymentQueries;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// Reads of the back office: payment list and detail, the bill with its payments, and the slip (design ITER4
// §3.3-3.4). Phone numbers are masked for employees; the owner sees them in full (design ITER3 §2.6).
@Service
@Transactional(readOnly = true)
public class AdminPaymentService {

    private static final String ADMIN = "ADMIN_COMPANY";
    private static final String PENDING = "PENDING";
    // 2 MB per slip, so at most 12 MB of slips in the heap at once.
    private static final int MAX_SLIP_DOWNLOADS = 6;
    // So the staff of one shop cannot take every slot while storage is slow.
    private static final int MAX_SLIP_DOWNLOADS_PER_SHOP = 2;
    private static final long SLIP_RETRY_AFTER_SECONDS = 5;

    private final AdminPaymentQueries queries;
    private final BillAccess bills;
    private final CompanySettingsService settings;
    private final ShopDirectory shops;
    private final ImageService images;
    private final AuditLogService audit;
    private final MemberLookup members;
    private final Clock clock;
    private final Semaphore slipDownloads = new Semaphore(MAX_SLIP_DOWNLOADS);
    private final ShopPermits slipDownloadsOfShop = new ShopPermits(MAX_SLIP_DOWNLOADS_PER_SHOP);

    public AdminPaymentService(
            AdminPaymentQueries queries,
            BillAccess bills,
            CompanySettingsService settings,
            ShopDirectory shops,
            ImageService images,
            AuditLogService audit,
            MemberLookup members,
            Clock clock) {
        this.queries = queries;
        this.bills = bills;
        this.settings = settings;
        this.shops = shops;
        this.images = images;
        this.audit = audit;
        this.members = members;
        this.clock = clock;
    }

    // statuses empty = PENDING only, the queue to confirm, which is listed oldest first; anything else newest first.
    public CursorResponse<AdminPaymentRow> list(
            long companyId,
            CurrentPrincipal staff,
            List<String> statuses,
            List<String> methods,
            LocalDate from,
            LocalDate to,
            String q,
            String cursor,
            int size) {
        List<String> wanted = statuses == null || statuses.isEmpty()
                ? List.of(PENDING)
                : statuses.stream().distinct().toList();
        HistoryQuery.Search search = HistoryQuery.search(q, ADMIN.equals(staff.role()));
        HistoryQuery.Range range = HistoryQuery.range(from, to, search != null, shops.timezone(companyId), clock);
        TimeCursor after = TimeCursor.decode(cursor);
        boolean oldestFirst = wanted.equals(List.of(PENDING));
        AdminPaymentQueries.Filter filter = new AdminPaymentQueries.Filter(
                wanted,
                methods == null ? List.of() : methods.stream().distinct().toList(),
                range.from(),
                range.to(),
                search,
                oldestFirst);
        List<AdminPaymentRow> rows = queries.page(companyId, filter, after, size).stream()
                .map(r -> masked(r, staff))
                .toList();
        return TimeCursor.page(rows, size, last -> new TimeCursor(last.createdAt(), last.id()));
    }

    public AdminPaymentRow detail(long companyId, CurrentPrincipal staff, long paymentId) {
        return queries.find(companyId, paymentId)
                .map(r -> masked(r, staff))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    // P9. The bill id must be of this shop: BillAccess reads through @TenantId and the SQL has company_id.
    // Design ITER6 §10.3: the member (phone masked for an employee), the special discount with who gave it, and
    // the employee's caps when the caller is an employee.
    public AdminBill bill(long companyId, CurrentPrincipal staff, long billId) {
        AdminBillView view = bills.adminView(companyId, billId);
        List<AdminPaymentRow> rows = queries.ofBill(companyId, billId).stream()
                .map(r -> masked(r, staff))
                .toList();
        boolean admin = ADMIN.equals(staff.role());
        AdminBill.BillMember member = view.customerId() == null
                ? null
                : members.member(companyId, view.customerId())
                        .map(m -> new AdminBill.BillMember(
                                m.id(),
                                m.displayName(),
                                admin || m.phone() == null ? m.phone() : Masking.phone(m.phone()),
                                m.pointsBalance()))
                        .orElse(null);
        AdminBillView.Manual manual = view.manual();
        AdminBill.ManualDiscount manualDiscount = manual == null
                ? null
                : new AdminBill.ManualDiscount(
                        manual.type(),
                        manual.value(),
                        manual.reason(),
                        manual.byUserId() == null
                                ? null
                                : queries.staffName(companyId, manual.byUserId())
                                        .orElse(null),
                        manual.at());
        AdminBill.DiscountCap cap = null;
        if (!admin) {
            DiscountSettingsDto caps = settings.discountSettings(companyId);
            cap = new AdminBill.DiscountCap(caps.employeeMaxSatang(), caps.employeeMaxPercent());
        }
        return AdminBill.of(view, settings.payment(companyId).enabledMethods(), rows, member, manualDiscount, cap);
    }

    // P3. No transaction: the download from storage must not hold a database connection (design ITER4 §11).
    // Every status may be viewed: the slip of a rejected payment is the evidence for a refund.
    @Transactional(propagation = Propagation.NEVER)
    public SlipContent slip(long companyId, long paymentId) {
        long imageId =
                queries.slipImageId(companyId, paymentId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!slipDownloadsOfShop.tryAcquire(companyId)) {
            throw slipBusy();
        }
        SlipContent content;
        try {
            if (!slipDownloads.tryAcquire()) {
                throw slipBusy();
            }
            try {
                content = images.openSlip(companyId, imageId);
            } finally {
                slipDownloads.release();
            }
        } finally {
            slipDownloadsOfShop.release(companyId);
        }
        audit.record(AuditAction.SLIP_VIEWED, companyId, "PAYMENT", paymentId, null);
        return content;
    }

    private static BusinessException slipBusy() {
        return new BusinessException(ErrorCode.RATE_LIMITED, Map.of("retryAfterSeconds", SLIP_RETRY_AFTER_SECONDS));
    }

    private static AdminPaymentRow masked(AdminPaymentRow row, CurrentPrincipal staff) {
        if (ADMIN.equals(staff.role()) || row.guestPhone() == null) {
            return row;
        }
        return row.withGuestPhone(Masking.phone(row.guestPhone()));
    }
}
