package com.vendora.ordering.service;

import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.realtime.BillEvent;
import com.vendora.common.realtime.BillEvents;
import com.vendora.common.security.TokenHasher;
import com.vendora.company.service.Capability;
import com.vendora.company.service.OrderingShop;
import com.vendora.company.service.ShopOrderingService;
import com.vendora.ordering.OrderLimits;
import com.vendora.ordering.dto.TableBulkRequest;
import com.vendora.ordering.dto.TableDto;
import com.vendora.ordering.dto.TableDto.OpenBillDto;
import com.vendora.ordering.dto.TableQrDto;
import com.vendora.ordering.dto.TableRequest;
import com.vendora.ordering.entity.Bill;
import com.vendora.ordering.entity.DiningTable;
import com.vendora.ordering.model.BillPaymentStatus;
import com.vendora.ordering.repository.BillRepository;
import com.vendora.ordering.repository.DiningTableRepository;
import com.vendora.ordering.repository.OrderRepository;
import com.vendora.ordering.repository.TableQueries;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Tables in the back office (3.2). companyId comes from TenantContext; the repositories are scoped by @TenantId.
// Every change locks the row first: an update writes all columns, so without the lock a rename could bring back a
// QR token that was just replaced.
@Service
@Transactional
public class TableService {

    private static final String ENTITY = "TABLE";

    private final DiningTableRepository tables;
    private final BillRepository bills;
    private final TableQueries queries;
    private final ShopOrderingService shops;
    private final AuditLogService audit;
    private final OrderRepository orders;
    private final BillEvents events;
    private final Clock clock;

    public TableService(
            DiningTableRepository tables,
            BillRepository bills,
            TableQueries queries,
            ShopOrderingService shops,
            AuditLogService audit,
            OrderRepository orders,
            BillEvents events,
            Clock clock) {
        this.tables = tables;
        this.bills = bills;
        this.queries = queries;
        this.shops = shops;
        this.audit = audit;
        this.orders = orders;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<TableDto> list(long companyId) {
        requireTableShop(companyId);
        Map<Long, OpenBillDto> open = queries.openBills(companyId);
        return tables.findLive().stream()
                .map(t -> toDto(t, open.get(t.getId())))
                .toList();
    }

    public TableDto create(long companyId, TableRequest req) {
        requireTableShop(companyId);
        return add(companyId, List.of(req.name()), req.seats()).getFirst();
    }

    // All or nothing: one duplicate name rolls back the whole set.
    public List<TableDto> createMany(long companyId, TableBulkRequest req) {
        requireTableShop(companyId);
        List<String> names = new ArrayList<>(req.count());
        for (int n = req.startAt(); n < req.startAt() + req.count(); n++) {
            names.add(req.prefix() + n);
        }
        return add(companyId, names, req.seats());
    }

    public TableDto update(long companyId, long id, TableRequest req) {
        requireTableShop(companyId);
        DiningTable table = lock(id);
        table.update(req.name(), req.seats(), req.sortOrder() == null ? table.getSortOrder() : req.sortOrder());
        tables.flush();
        return toDto(table, queries.openBill(companyId, id));
    }

    public void delete(long companyId, long id) {
        requireTableShop(companyId);
        DiningTable table = lock(id);
        if (bills.findOpenOfTable(id).isPresent()) {
            throw new BusinessException(ErrorCode.TABLE_HAS_OPEN_BILL);
        }
        table.delete(clock.instant());
        audit.record(AuditAction.TABLE_DELETED, companyId, ENTITY, id, Map.of("name", table.getName()));
    }

    // Allowed while a bill is open (design ITER3 Q3): the shop uses it to stop someone who orders from outside.
    public TableQrDto regenerateQr(long companyId, long id) {
        OrderingShop shop = requireTableShop(companyId);
        DiningTable table = lock(id);
        table.replaceQrToken(TokenHasher.newOpaqueToken());
        audit.record(AuditAction.TABLE_QR_REGENERATED, companyId, ENTITY, id, Map.of("name", table.getName()));
        return toQr(shop, table);
    }

    public TableDto setOrdering(long companyId, long id, boolean enabled) {
        requireTableShop(companyId);
        DiningTable table = lock(id);
        table.setOrderingEnabled(enabled);
        return toDto(table, queries.openBill(companyId, id));
    }

    public TableDto openBill(long companyId, long staffId, long id) {
        requireTableShop(companyId);
        DiningTable table = lock(id);
        if (bills.findOpenOfTable(id).isPresent()) {
            throw new BusinessException(ErrorCode.TABLE_HAS_OPEN_BILL);
        }
        bills.saveAndFlush(Bill.forTable(TokenHasher.newPublicToken(), id, staffId, clock.instant()));
        return toDto(table, queries.openBill(companyId, id));
    }

    // Guests sat down, a bill was opened and they left without ordering: staff free the table themselves. A bill
    // with an order or a payment is not empty: it is paid or voided instead (ER-004-001 / ER-004-005).
    public TableDto closeEmptyBill(long companyId, long id) {
        requireTableShop(companyId);
        DiningTable table = lock(id);
        Bill bill = bills.lockOpenOfTable(id).orElseThrow(() -> new BusinessException(ErrorCode.BILL_NOT_OPEN));
        if (bill.getPaymentStatus() != BillPaymentStatus.UNPAID) {
            throw new BusinessException(ErrorCode.BILL_PAYMENT_IN_PROGRESS);
        }
        if (orders.countOfBill(bill.getId()) > 0) {
            throw new BusinessException(ErrorCode.ORDER_INVALID_STATUS);
        }
        bill.cancel(null, clock.instant());
        audit.record(AuditAction.BILL_VOIDED, companyId, "BILL", bill.getId(), Map.of("empty", true));
        events.publishAfterCommit(companyId, bill.getId(), BillEvent.Type.BILL_CLOSED);
        return toDto(table, null);
    }

    // No ids = every table. An id that is not ours is 404, like any other path.
    @Transactional(readOnly = true)
    public List<TableQrDto> qrSheet(long companyId, List<Long> ids) {
        OrderingShop shop = requireTableShop(companyId);
        List<DiningTable> live = tables.findLive();
        if (ids == null || ids.isEmpty()) {
            return live.stream().map(t -> toQr(shop, t)).toList();
        }
        Set<Long> wanted = new HashSet<>(ids);
        List<TableQrDto> sheet = live.stream()
                .filter(t -> wanted.contains(t.getId()))
                .map(t -> toQr(shop, t))
                .toList();
        if (sheet.size() != wanted.size()) {
            throw notFound();
        }
        return sheet;
    }

    private List<TableDto> add(long companyId, List<String> names, Integer seats) {
        queries.lockTableLimit(companyId);
        if (tables.countLive() + names.size() > OrderLimits.MAX_TABLES) {
            throw new BusinessException(ErrorCode.TABLE_LIMIT_REACHED, Map.of("limit", OrderLimits.MAX_TABLES));
        }
        int last = queries.lastSortOrder(companyId);
        List<DiningTable> added = new ArrayList<>(names.size());
        for (String name : names) {
            // At the maximum the id breaks the tie.
            last = Math.min(last + 1, TableRequest.MAX_SORT_ORDER);
            added.add(DiningTable.create(name, seats, last, TokenHasher.newOpaqueToken()));
        }
        return tables.saveAllAndFlush(added).stream().map(t -> toDto(t, null)).toList();
    }

    private OrderingShop requireTableShop(long companyId) {
        return shops.require(companyId, Capability.TABLE_ORDERING, false);
    }

    private DiningTable lock(long id) {
        return tables.lockLive(id).orElseThrow(TableService::notFound);
    }

    private static TableDto toDto(DiningTable t, OpenBillDto openBill) {
        return new TableDto(t.getId(), t.getName(), t.getSeats(), t.isOrderingEnabled(), t.getSortOrder(), openBill);
    }

    private static TableQrDto toQr(OrderingShop shop, DiningTable t) {
        return new TableQrDto(t.getId(), t.getName(), t.getSeats(), "/s/" + shop.slug() + "/t/" + t.getQrToken());
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND);
    }
}
