package com.vendora.staff.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.staff.dto.StaffDto;
import com.vendora.staff.entity.User;
import com.vendora.staff.mapper.StaffMapper;
import com.vendora.staff.model.StaffAccount;
import com.vendora.staff.repository.UserRepository;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Public API of the staff module; other modules never touch User or UserRepository.
@Service
@Transactional
public class UserAccountService {

    private final UserRepository users;
    private final StaffMapper mapper;
    private final Clock clock;

    public UserAccountService(UserRepository users, StaffMapper mapper, Clock clock) {
        this.users = users;
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Optional<StaffAccount> findByEmail(String email) {
        return users.findByEmail(email.toLowerCase(Locale.ROOT)).map(mapper::toAccount);
    }

    @Transactional(readOnly = true)
    public Optional<StaffAccount> findById(long id) {
        return users.findById(id).map(mapper::toAccount);
    }

    // Design ITER5 §1: the name printed on a receipt as the staff who took the money. Only within the shop; the
    // account itself (with its password hash) does not leave the module.
    @Transactional(readOnly = true)
    public Optional<String> fullName(long companyId, long userId) {
        return users.findByIdAndCompanyId(userId, companyId).map(User::getFullName);
    }

    public void touchLastLogin(long id) {
        users.touchLastLogin(id, clock.instant());
    }

    public void changePassword(long id, String passwordHash) {
        users.updatePassword(id, passwordHash, clock.instant());
    }

    public StaffAccount markEmailVerified(long id) {
        User user = load(id);
        user.markEmailVerified(clock.instant());
        return mapper.toAccount(user);
    }

    public StaffAccount createOwner(long companyId, String email, String passwordHash, String fullName, String locale) {
        return mapper.toAccount(users.saveAndFlush(User.owner(companyId, email, passwordHash, fullName, locale)));
    }

    // Caller checks that the account is still INVITED.
    public StaffAccount acceptInvite(long id, String fullName, String passwordHash) {
        User user = load(id);
        user.acceptInvite(fullName, passwordHash, clock.instant());
        return mapper.toAccount(user);
    }

    @Transactional(readOnly = true)
    public List<StaffDto> listByCompany(long companyId) {
        return users.findByCompanyIdOrderById(companyId).stream()
                .map(mapper::toDto)
                .toList();
    }

    private User load(long id) {
        return users.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }
}
