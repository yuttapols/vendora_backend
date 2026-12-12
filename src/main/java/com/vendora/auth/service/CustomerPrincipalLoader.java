package com.vendora.auth.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.tenant.CompanyStatus;
import com.vendora.common.tenant.CompanyStatusCache;
import com.vendora.loyalty.model.CustomerAccount;
import com.vendora.loyalty.service.CustomerAccountService;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Component;

@Component
public class CustomerPrincipalLoader implements PrincipalLoader {

    private final CustomerAccountService customers;
    private final CompanyStatusCache companyStatus;

    public CustomerPrincipalLoader(CustomerAccountService customers, CompanyStatusCache companyStatus) {
        this.customers = customers;
        this.companyStatus = companyStatus;
    }

    @Override
    public PrincipalType type() {
        return PrincipalType.CUSTOMER;
    }

    // Lookup runs in the shop of the URL. A token of another shop is just unknown here and is not revoked.
    @Override
    public CurrentPrincipal loadActive(long principalId) {
        CustomerAccount account = customers
                .findById(principalId)
                .orElseThrow(() -> new BadCredentialsException("Customer not in this shop"));
        if (!account.active()) {
            throw new BusinessException(ErrorCode.ACCOUNT_DISABLED);
        }
        if (companyStatus.status(account.companyId()) == CompanyStatus.SUSPENDED) {
            throw new BusinessException(ErrorCode.COMPANY_SUSPENDED);
        }
        return principalOf(account);
    }

    static CurrentPrincipal principalOf(CustomerAccount account) {
        return new CurrentPrincipal(
                PrincipalType.CUSTOMER, account.id(), "CUSTOMER", account.companyId(), account.tokenVersion());
    }
}
