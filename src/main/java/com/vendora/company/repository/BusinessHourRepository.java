package com.vendora.company.repository;

import com.vendora.company.entity.BusinessHour;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BusinessHourRepository extends JpaRepository<BusinessHour, BusinessHour.Key> {

    List<BusinessHour> findByCompanyIdOrderByDayOfWeek(Long companyId);

    boolean existsByCompanyIdAndClosedFalse(Long companyId);
}
