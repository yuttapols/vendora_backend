package com.vendora.staff.mapper;

import com.vendora.staff.dto.StaffDto;
import com.vendora.staff.entity.User;
import com.vendora.staff.model.StaffAccount;
import org.mapstruct.Mapper;

@Mapper
public interface StaffMapper {

    StaffAccount toAccount(User user);

    StaffDto toDto(User user);
}
