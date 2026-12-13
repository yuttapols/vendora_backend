package com.vendora.loyalty.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.event.CustomerRegistered;
import com.vendora.loyalty.entity.Customer;
import com.vendora.loyalty.mapper.CustomerMapper;
import com.vendora.loyalty.model.CustomerAccount;
import com.vendora.loyalty.repository.CustomerRepository;
import java.time.Clock;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Public API of the loyalty module. Works inside the tenant of the current request.
@Service
@Transactional
public class CustomerAccountService {

    private final CustomerRepository customers;
    private final CustomerMapper mapper;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public CustomerAccountService(
            CustomerRepository customers, CustomerMapper mapper, ApplicationEventPublisher events, Clock clock) {
        this.customers = customers;
        this.mapper = mapper;
        this.events = events;
        this.clock = clock;
    }

    // guestId links earlier guest orders of this device (BR-U7): the ordering module listens in this transaction.
    public CustomerAccount register(
            String phone,
            String email,
            String passwordHash,
            String displayName,
            String locale,
            Optional<UUID> guestId) {
        if ((phone != null && customers.existsByPhone(phone)) || (email != null && customers.existsByEmail(email))) {
            throw new BusinessException(ErrorCode.CUSTOMER_ALREADY_EXISTS);
        }
        Customer customer = customers.saveAndFlush(Customer.register(phone, email, passwordHash, displayName, locale));
        guestId.ifPresent(
                id -> events.publishEvent(new CustomerRegistered(customer.getCompanyId(), customer.getId(), id)));
        return mapper.toAccount(customer);
    }

    // An identifier with @ is an email, anything else a phone number.
    @Transactional(readOnly = true)
    public Optional<CustomerAccount> findByIdentifier(String identifier) {
        String value = identifier.strip().toLowerCase(Locale.ROOT);
        return (value.contains("@") ? customers.findByEmail(value) : customers.findByPhone(value))
                .map(mapper::toAccount);
    }

    @Transactional(readOnly = true)
    public Optional<CustomerAccount> findByEmail(String email) {
        return customers.findByEmail(email.strip()).map(mapper::toAccount);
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

    // checkedHash: the hash the current password was compared with, outside this transaction.
    public void replacePassword(long id, String checkedHash, String passwordHash) {
        requireStillValid(customers.replacePassword(id, checkedHash, passwordHash, clock.instant()));
    }

    public void changePhone(long id, String checkedHash, String phone) {
        if (customers.existsByPhone(phone)) {
            throw new BusinessException(ErrorCode.CUSTOMER_ALREADY_EXISTS);
        }
        requireStillValid(customers.updatePhone(id, checkedHash, phone, clock.instant()));
    }

    private static void requireStillValid(int updated) {
        if (updated == 0) {
            throw new BusinessException(ErrorCode.CURRENT_PASSWORD_WRONG);
        }
    }

    public CustomerAccount updateProfile(long id, String displayName, String locale) {
        Customer customer = customers.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        customer.changeProfile(displayName, locale);
        return mapper.toAccount(customer);
    }
}
