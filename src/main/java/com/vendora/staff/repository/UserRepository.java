package com.vendora.staff.repository;

import com.vendora.staff.entity.User;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmailIgnoreCase(String email);

    Optional<User> findByIdAndCompanyId(Long id, Long companyId);
}
