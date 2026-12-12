package com.vendora.company.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.tenant.SlugPolicy;
import com.vendora.company.entity.Company;
import com.vendora.company.entity.ShopType;
import com.vendora.company.repository.CompanyRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// New shop with the BR-C10 defaults. A taken slug fails on the unique constraint (SLUG_TAKEN).
@Component
public class CompanyCreator {

    private final CompanyRepository companies;

    public CompanyCreator(CompanyRepository companies) {
        this.companies = companies;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Company create(String slug, String name, ShopType shopType, String locale) {
        if (SlugPolicy.check(slug).isPresent()) {
            throw new BusinessException(ErrorCode.SLUG_RESERVED);
        }
        Company company = companies.saveAndFlush(Company.signUp(slug, name, shopType, locale));
        companies.insertDefaultPaymentSettings(company.getId());
        companies.insertDefaultBusinessHours(company.getId());
        return company;
    }
}
