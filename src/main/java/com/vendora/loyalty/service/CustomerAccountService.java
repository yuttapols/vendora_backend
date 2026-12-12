package com.vendora.loyalty.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.loyalty.entity.Customer;
import com.vendora.loyalty.mapper.CustomerMapper;
import com.vendora.loyalty.model.CustomerAccount;
import com.vendora.loyalty.repository.CustomerRepository;
import java.time.Clock;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Public API of the loyalty module. Works inside the tenant of the current request.
@Service
@Transactional
public class CustomerAccountService {

    private final CustomerRepository customers;
    private final CustomerMapper mapper;
    private final Clock clock;

    public CustomerAccountService(CustomerRepository customers, CustomerMapper mapper, Clock clock) {
        this.customers = customers;
        this.mapper = mapper;
        this.clock = clock;
    }

    // guestId links earlier guest orders (BR-U7); orders arrive in Iteration 3.
    public CustomerAccount register(
            String phone,
            String email,
            String passwordHash,
            String displayName,
            String locale,
            Optional<UUID> guestId) {
        if ((phone != null && customers.existsByPhone(phone))
                || (email != null && customers.existsByEmailIgnoreCase(email))) {
            throw new BusinessException(ErrorCode.CUSTOMER_ALREADY_EXISTS);
        }
        return mapper.toAccount(
                customers.saveAndFlush(Customer.register(phone, email, passwordHash, displayName, locale)));
    }

    // An identifier with @ is an email, anything else a phone number.
    @Transactional(readOnly = true)
    public Optional<CustomerAccount> findByIdentifier(String identifier) {
        String value = identifier.strip().toLowerCase(Locale.ROOT);
        return (value.contains("@") ? customers.findByEmailIgnoreCase(value) : customers.findByPhone(value))
                .map(mapper::toAccount);
    }

    @Transactional(readOnly = true)
    public Optional<CustomerAccount> findByEmail(String email) {
        return customers.findByEmailIgnoreCase(email.strip()).map(mapper::toAccount);
    }

    @Transactional(readOnly = true)
    public Optional<CustomerAccount> findById(long id) {
        return customers.findById(id).map(mapper::toAccount);
    }

    public void touchLastLogin(long id) {
        customers.touchLastLogin(id, clock.instant());
    }

    public void changePassword(long id, String passwordHash) {
        customers.updatePassword(id, passwordHash, clock.instant());
    }

    public CustomerAccount updateProfile(long id, String displayName, String locale) {
        Customer customer = customers.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        customer.changeProfile(displayName, locale);
        return mapper.toAccount(customer);
    }
}
