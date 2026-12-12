package com.vendora.loyalty.mapper;

import com.vendora.loyalty.entity.Customer;
import com.vendora.loyalty.model.CustomerAccount;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper
public interface CustomerMapper {

    @Mapping(target = "active", expression = "java(customer.getStatus() == Customer.Status.ACTIVE)")
    CustomerAccount toAccount(Customer customer);
}
