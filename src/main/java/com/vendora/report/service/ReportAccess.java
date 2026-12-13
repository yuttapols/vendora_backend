package com.vendora.report.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.tenant.ShopDirectory;
import org.springframework.stereotype.Component;

// The one place that decides whether an employee may see sales (design ITER4 §2 rule 3). The setting is read from
// the database on every request; the permissions claim of the JWT may be up to 15 minutes old.
@Component
public class ReportAccess {

    private static final String ADMIN = "ADMIN_COMPANY";
    private static final String EMPLOYEE = "EMPLOYEE";

    private final ShopDirectory shops;

    public ReportAccess(ShopDirectory shops) {
        this.shops = shops;
    }

    public boolean canViewSales(long companyId, CurrentPrincipal principal) {
        if (ADMIN.equals(principal.role())) {
            return true;
        }
        return EMPLOYEE.equals(principal.role()) && shops.employeeCanViewReports(companyId);
    }

    // ER-001-014 for an employee of a shop that has not turned the setting on.
    public void requireSales(long companyId, CurrentPrincipal principal) {
        if (!canViewSales(companyId, principal)) {
            throw new BusinessException(ErrorCode.PERMISSION_DENIED);
        }
    }
}
