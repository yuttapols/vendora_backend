package com.vendora.auth.service;

import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.PrincipalType;

// One per principal type; lets refresh tokens stay independent of staff/customer modules.
public interface PrincipalLoader {

    PrincipalType type();

    // Throws BusinessException when the account or its shop may no longer sign in.
    CurrentPrincipal loadActive(long principalId);
}
