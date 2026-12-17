package com.vendora.loyalty.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.response.CursorResponse;
import com.vendora.common.response.TimeCursor;
import com.vendora.loyalty.dto.MyPointRow;
import com.vendora.loyalty.dto.MyPoints;
import com.vendora.loyalty.model.Member;
import com.vendora.loyalty.model.PointsSettings;
import com.vendora.loyalty.repository.CustomerQueries;
import com.vendora.loyalty.repository.PointsQueries;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// CP1 (design ITER6 §9.2): a member's own balance and history. customerId comes from the member's token only.
@Service
@Transactional(readOnly = true)
public class CustomerPointsService {

    private static final int PAGE_SIZE = 20;

    private final PointsQueries points;
    private final CustomerQueries queries;
    private final PointsSettingsReader settings;

    public CustomerPointsService(PointsQueries points, CustomerQueries queries, PointsSettingsReader settings) {
        this.points = points;
        this.queries = queries;
        this.settings = settings;
    }

    public MyPoints mine(long companyId, long customerId, String cursor) {
        TimeCursor after = TimeCursor.decode(cursor);
        Member member =
                points.member(companyId, customerId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        PointsSettings rates = settings.read(companyId);
        List<CustomerQueries.MyRow> rows = queries.myHistory(companyId, customerId, after, PAGE_SIZE + 1);
        CursorResponse<CustomerQueries.MyRow> page = TimeCursor.page(
                rows, PAGE_SIZE, last -> new TimeCursor(last.row().createdAt(), last.id()));
        List<MyPointRow> items =
                page.items().stream().map(CustomerQueries.MyRow::row).toList();
        return new MyPoints(
                member.pointsBalance(),
                rates.enabled(),
                rates.earnSatangPerPoint(),
                rates.redeemSatangPerPoint(),
                new CursorResponse<>(items, page.nextCursor()));
    }
}
