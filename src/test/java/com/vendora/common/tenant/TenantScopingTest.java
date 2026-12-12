package com.vendora.common.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vendora.loyalty.entity.Customer;
import com.vendora.loyalty.repository.CustomerRepository;
import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.TestDataFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

class TenantScopingTest extends AbstractIntegrationTest {

    @Autowired
    CustomerRepository customers;

    long shopA;
    long shopB;

    @BeforeEach
    void shops() {
        shopA = TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        shopB = TestDataFactory.company(jdbc, "shop-b", "DINE_IN_TABLE");
    }

    @Test
    void insert_setsCompanyIdFromContext() {
        Customer saved = TenantContext.callAs(shopA, () -> customers.save(newCustomer("0811111111")));
        Long companyId = jdbc.sql("SELECT company_id FROM customers WHERE id = :id")
                .param("id", saved.getId())
                .query(Long.class)
                .single();
        assertThat(companyId).isEqualTo(shopA);
        assertThat(saved.getCompanyId()).isEqualTo(shopA);
    }

    @Test
    void find_inOtherTenant_returnsEmpty() {
        Customer saved = TenantContext.callAs(shopA, () -> customers.save(newCustomer("0811111111")));
        assertThat(TenantContext.callAs(shopB, () -> customers.findById(saved.getId())))
                .isEmpty();
        assertThat(TenantContext.callAs(shopA, () -> customers.findById(saved.getId())))
                .isPresent();
    }

    @Test
    void derivedQuery_isScoped() {
        TenantContext.runAs(shopA, () -> customers.save(newCustomer("0822222222")));
        Customer inB = TenantContext.callAs(shopB, () -> customers.save(newCustomer("0822222222")));
        assertThat(TenantContext.callAs(shopB, () -> customers.findByPhone("0822222222")))
                .hasValueSatisfying(c -> assertThat(c.getId()).isEqualTo(inB.getId()));
        assertThat(TenantContext.callAs(shopA, () -> customers.findAll())).hasSize(1);
    }

    @Test
    void noTenant_readReturnsNothing_writeFails() {
        TenantContext.runAs(shopA, () -> customers.save(newCustomer("0833333333")));
        assertThat(customers.findAll()).isEmpty();
        assertThatThrownBy(() -> customers.save(newCustomer("0844444444")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void contextIsClearedAfterRunAs() {
        TenantContext.runAs(shopA, () -> assertThat(TenantContext.require()).isEqualTo(shopA));
        assertThat(TenantContext.current()).isEmpty();
        assertThatThrownBy(TenantContext::require).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void nestedRunAs_restoresOuterTenant() {
        TenantContext.runAs(shopA, () -> {
            TenantContext.runAs(shopB, () -> assertThat(TenantContext.require()).isEqualTo(shopB));
            assertThat(TenantContext.require()).isEqualTo(shopA);
        });
    }

    @Test
    void auditingFillsTimestampsFromClock() {
        Customer saved = TenantContext.callAs(shopA, () -> customers.save(newCustomer("0855555555")));
        assertThat(saved.getCreatedAt()).isEqualTo(clock.instant());
        assertThat(saved.getUpdatedAt()).isEqualTo(clock.instant());
    }

    private static Customer newCustomer(String phone) {
        return Customer.register(phone, null, "{bcrypt}hash", "Somchai", "th");
    }
}
