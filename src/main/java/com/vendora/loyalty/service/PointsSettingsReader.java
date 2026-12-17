package com.vendora.loyalty.service;

import com.vendora.company.service.CompanySettingsService;
import com.vendora.company.service.PointsRates;
import com.vendora.loyalty.model.PointsSettings;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// The points settings of a shop, read at the moment they are used (BR-PT6): a new rate applies to bills paid or
// redeemed after it is saved.
@Service
@Transactional(readOnly = true)
public class PointsSettingsReader {

    private final CompanySettingsService settings;

    public PointsSettingsReader(CompanySettingsService settings) {
        this.settings = settings;
    }

    public PointsSettings read(long companyId) {
        PointsRates rates = settings.points(companyId);
        return new PointsSettings(rates.enabled(), rates.earnSatangPerPoint(), rates.redeemSatangPerPoint());
    }
}
