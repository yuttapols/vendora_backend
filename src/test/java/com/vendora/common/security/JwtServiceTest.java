package com.vendora.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.vendora.common.config.VendoraProperties;
import com.vendora.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.CredentialsExpiredException;

class JwtServiceTest {

    static final String SECRET_1 = b64("first-secret-that-is-at-least-32-bytes!!");
    static final String SECRET_2 = b64("second-secret-that-is-at-least-32-bytes!");

    final MutableClock clock = new MutableClock(Instant.parse("2026-12-14T05:00:00Z"));
    final JwtService service = new JwtService(jwt("k1", SECRET_1, null), clock);

    @Test
    void issueThenVerify_roundTripsAllClaims() {
        CurrentPrincipal p = new CurrentPrincipal(PrincipalType.STAFF, 7, "ADMIN_COMPANY", 3L, 2);
        assertThat(service.verify(service.issueAccess(p))).isEqualTo(p);
    }

    @Test
    void expiredToken_throwsCredentialsExpired() {
        String token = service.issueAccess(new CurrentPrincipal(PrincipalType.CUSTOMER, 9, "CUSTOMER", 3L, 0));
        clock.advance(Duration.ofMinutes(16));
        assertThatThrownBy(() -> service.verify(token)).isInstanceOf(CredentialsExpiredException.class);
    }

    @Test
    void wrongAudience_rejected() throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("7")
                .issuer("vendora")
                .audience("someone-else")
                .claim("typ", "STAFF")
                .claim("role", "EMPLOYEE")
                .claim("tv", 0)
                .expirationTime(Date.from(clock.instant().plusSeconds(600)))
                .build();
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.HS256).keyID("k1").build(), claims);
        jwt.sign(new MACSigner(Base64.getDecoder().decode(SECRET_1)));
        assertThatThrownBy(() -> service.verify(jwt.serialize())).isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void tokenSignedWithOtherSecret_rejected() {
        JwtService other = new JwtService(jwt("k1", SECRET_2, null), clock);
        String token = other.issueAccess(new CurrentPrincipal(PrincipalType.STAFF, 1, "EMPLOYEE", 3L, 0));
        assertThatThrownBy(() -> service.verify(token)).isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void garbageToken_rejected() {
        assertThatThrownBy(() -> service.verify("not-a-jwt")).isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void tokenSignedWithPreviousSecret_stillVerifies() {
        CurrentPrincipal p = new CurrentPrincipal(PrincipalType.STAFF, 1, "EMPLOYEE", 3L, 0);
        String oldToken = service.issueAccess(p);
        JwtService rotated = new JwtService(jwt("k2", SECRET_2, SECRET_1), clock);
        assertThat(rotated.verify(oldToken)).isEqualTo(p);
    }

    @Test
    void superAdminToken_hasNoCidClaim() throws Exception {
        String token = service.issueAccess(new CurrentPrincipal(PrincipalType.STAFF, 1, "SUPER_ADMIN", null, 0));
        JWTClaimsSet claims = SignedJWT.parse(token).getJWTClaimsSet();
        assertThat(claims.getClaims()).doesNotContainKey("cid");
        assertThat(claims.getIssuer()).isEqualTo("vendora");
        assertThat(claims.getAudience()).containsExactly("vendora-api");
        assertThat(claims.getJWTID()).isNotBlank();
        assertThat(service.verify(token).companyId()).isNull();
    }

    static VendoraProperties.Jwt jwt(String kid, String current, String previous) {
        return new VendoraProperties.Jwt(
                kid, current, previous, Duration.ofMinutes(15), Duration.ofDays(14), Duration.ofDays(30));
    }

    static String b64(String raw) {
        return Base64.getEncoder().encodeToString(raw.getBytes());
    }
}
