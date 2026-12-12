package com.vendora.platform.service;

import com.vendora.company.dto.CompanyAdminDto;
import com.vendora.company.service.CompanyAdminService;
import com.vendora.platform.dto.ConsoleCompanyDetail;
import com.vendora.platform.dto.ConsoleCreateCompanyRequest;
import com.vendora.staff.service.StaffService;
import com.vendora.staff.service.UserAccountService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConsoleService {

    private final CompanyAdminService companies;
    private final StaffService staff;
    private final UserAccountService accounts;

    public ConsoleService(CompanyAdminService companies, StaffService staff, UserAccountService accounts) {
        this.companies = companies;
        this.staff = staff;
        this.accounts = accounts;
    }

    @Transactional(readOnly = true)
    public ConsoleCompanyDetail detail(long companyId) {
        return new ConsoleCompanyDetail(companies.detail(companyId), accounts.listByCompany(companyId), null);
    }

    // One transaction: a taken owner email leaves no half-created shop.
    @Transactional
    public CompanyAdminDto create(ConsoleCreateCompanyRequest req) {
        CompanyAdminDto company = companies.create(req.slug(), req.shopName(), req.shopType(), req.locale());
        staff.inviteOwner(company.id(), req.ownerEmail(), req.ownerFullName());
        return company;
    }
}
