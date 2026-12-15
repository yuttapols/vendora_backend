package com.vendora.receipt.service;

import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.company.service.CompanySettingsService;
import com.vendora.ordering.service.BillAccess;
import com.vendora.receipt.dto.AdminReceipt;
import com.vendora.receipt.dto.PublicReceipt;
import com.vendora.receipt.dto.ReceiptPrint;
import com.vendora.receipt.entity.Receipt;
import com.vendora.receipt.model.ReceiptSnapshot;
import com.vendora.receipt.repository.ReceiptQueries;
import com.vendora.receipt.repository.ReceiptRepository;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

// RC1-RC3 (design ITER5 §4). companyId always comes from the caller's tenant; a bill or receipt of another shop, a
// bill without a receipt (unpaid, or paid before Iteration 5) and an unknown id are all ER-000-004.
@Service
@Transactional(readOnly = true)
public class ReceiptService {

    private final ReceiptRepository receipts;
    private final ReceiptQueries queries;
    private final BillAccess bills;
    private final CompanySettingsService settings;
    private final AuditLogService audit;
    private final JsonMapper json;

    public ReceiptService(
            ReceiptRepository receipts,
            ReceiptQueries queries,
            BillAccess bills,
            CompanySettingsService settings,
            AuditLogService audit,
            JsonMapper json) {
        this.receipts = receipts;
        this.queries = queries;
        this.bills = bills;
        this.settings = settings;
        this.audit = audit;
        this.json = json;
    }

    // RC1: the latest receipt of the bill, a voided one included (the print page marks it VOID).
    public AdminReceipt admin(long companyId, long billId) {
        Receipt r = latest(companyId, billId);
        return new AdminReceipt(
                r.getId(),
                r.getBillId(),
                r.getReceiptNo(),
                r.getIssuedAt(),
                r.getPrintCount(),
                r.getVoidedAt() != null,
                r.getVoidedAt(),
                settings.receiptSettings(companyId).paperWidth(),
                snapshot(r));
    }

    // RC2: called once staff confirm the paper came out (design §9.1, G1). Every print from the second on is a copy
    // and is audited.
    @Transactional
    public ReceiptPrint printed(long companyId, long receiptId) {
        ReceiptQueries.Printed printed = queries.printed(companyId, receiptId).orElseThrow(ReceiptService::notFound);
        boolean copy = printed.printCount() >= 2;
        if (copy) {
            audit.record(
                    AuditAction.RECEIPT_REPRINTED,
                    companyId,
                    "RECEIPT",
                    receiptId,
                    Map.of("receiptNo", printed.receiptNo(), "printCount", printed.printCount()));
        }
        return new ReceiptPrint(printed.printCount(), copy);
    }

    // RC3: the bill token is checked (format, shop not suspended, bill of this shop) by BillAccess, as for the bill
    // page.
    public PublicReceipt forCustomer(long companyId, String billToken) {
        long billId = bills.requireId(companyId, billToken);
        Receipt r = latest(companyId, billId);
        return PublicReceipt.of(snapshot(r), r.getVoidedAt() != null);
    }

    private Receipt latest(long companyId, long billId) {
        return receipts.findFirstByCompanyIdAndBillIdOrderByIdDesc(companyId, billId)
                .orElseThrow(ReceiptService::notFound);
    }

    // Unknown fields are ignored (version rule of ReceiptSnapshot); v 1 is the only version so far.
    private ReceiptSnapshot snapshot(Receipt r) {
        return json.readValue(r.getSnapshot(), ReceiptSnapshot.class);
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND);
    }
}
