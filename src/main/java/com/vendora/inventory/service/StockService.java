package com.vendora.inventory.service;

import com.vendora.catalog.service.MenuCache;
import com.vendora.catalog.service.ProductThumbnails;
import com.vendora.catalog.service.StockLevels;
import com.vendora.catalog.service.StockLevels.Level;
import com.vendora.catalog.service.StockLevels.State;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import com.vendora.common.response.PageResponse;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.tenant.ShopDirectory;
import com.vendora.inventory.dto.StockAdjustRequest;
import com.vendora.inventory.dto.StockAdjustResult;
import com.vendora.inventory.dto.StockItemDto;
import com.vendora.inventory.repository.StockListRepository;
import com.vendora.inventory.repository.StockMovementRepository;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Manual stock changes (BR-S5, BR-S6). companyId comes from TenantContext.
@Service
@Transactional
public class StockService {

    private static final String EMPLOYEE = "EMPLOYEE";

    private final StockLevels levels;
    private final StockMovementRepository movements;
    private final StockListRepository list;
    private final ShopDirectory shops;
    private final MenuCache menu;
    private final ProductThumbnails thumbnails;
    private final Clock clock;

    public StockService(
            StockLevels levels,
            StockMovementRepository movements,
            StockListRepository list,
            ShopDirectory shops,
            MenuCache menu,
            ProductThumbnails thumbnails,
            Clock clock) {
        this.levels = levels;
        this.movements = movements;
        this.list = list;
        this.shops = shops;
        this.menu = menu;
        this.thumbnails = thumbnails;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<StockItemDto> list(long companyId, boolean lowOnly, String q, int page, int size) {
        List<StockListRepository.Row> rows = list.page(companyId, lowOnly, q, size, (long) page * size);
        Map<Long, String> urls = thumbnails.of(
                companyId,
                rows.stream()
                        .map(StockListRepository.Row::imageId)
                        .filter(Objects::nonNull)
                        .toList());
        return new PageResponse<>(
                rows.stream()
                        .map(r -> r.imageId() == null ? r.item() : r.item().withThumbnail(urls.get(r.imageId())))
                        .toList(),
                page,
                size,
                list.count(companyId, lowOnly, q));
    }

    // One transaction: permission, atomic change, movement. A failed movement insert rolls the stock back.
    public StockAdjustResult adjust(long companyId, CurrentPrincipal actor, long productId, StockAdjustRequest req) {
        if (EMPLOYEE.equals(actor.role()) && !shops.employeeCanAdjustStock(companyId)) {
            throw new BusinessException(ErrorCode.PERMISSION_DENIED);
        }
        int delta = req.quantity();
        validate(req);
        Level level = levels.change(companyId, productId, delta).orElseThrow(() -> whyNot(companyId, productId));
        int after = level.qtyAfter();
        long movementId = movements.insert(
                companyId, productId, delta, after, req.type(), null, req.note(), actor.id(), clock.instant());
        if ((after == 0) != (after - delta == 0)) {
            menu.invalidateAfterCommit(companyId);
        }
        return new StockAdjustResult(productId, after, after <= level.lowStockThreshold(), after == 0, movementId);
    }

    private static void validate(StockAdjustRequest req) {
        if ("RESTOCK".equals(req.type()) && req.quantity() < 1) {
            throw invalid("quantity", "Min", "validation.stock.restockPositive");
        }
        if ("ADJUST".equals(req.type())) {
            if (req.quantity() == 0) {
                throw invalid("quantity", "NotZero", "validation.notZero");
            }
            if (req.note() == null) {
                throw new InvalidFieldsException(List.of(InvalidField.required("note")));
            }
        }
    }

    private BusinessException whyNot(long companyId, long productId) {
        State state = levels.state(companyId, productId).orElse(null);
        if (state == null) {
            return new BusinessException(ErrorCode.NOT_FOUND);
        }
        if (!state.trackStock()) {
            return new BusinessException(ErrorCode.STOCK_NOT_TRACKED);
        }
        return new BusinessException(
                ErrorCode.STOCK_OUT_OF_RANGE, Map.of("stockQty", state.stockQty()), state.stockQty());
    }

    private static InvalidFieldsException invalid(String field, String code, String key) {
        return new InvalidFieldsException(List.of(new InvalidField(field, code, key)));
    }
}
