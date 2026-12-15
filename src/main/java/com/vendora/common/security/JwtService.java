package com.vendora.common.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.vendora.common.config.VendoraProperties;
import java.text.ParseException;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.CredentialsExpiredException;

public class JwtService {

    static final String ISSUER = "vendora";
    static final String AUDIENCE = "vendora-api";

    private final String currentKid;
    private final byte[] currentKey;
    private final byte[] previousKey;
    private final VendoraProperties.Jwt props;
    private final Clock clock;

    public JwtService(VendoraProperties.Jwt props, Clock clock) {
        this.props = props;
        this.clock = clock;
        this.currentKid = props.currentKid();
        this.currentKey = Base64.getDecoder().decode(props.currentSecret());
        this.previousKey =
                props.previousSecret() == null || props.previousSecret().isBlank()
                        ? null
                        : Base64.getDecoder().decode(props.previousSecret());
    }

    public String issueAccess(CurrentPrincipal p) {
        Instant now = clock.instant();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .subject(String.valueOf(p.id()))
                .claim("typ", p.type().name())
                .claim("role", p.role())
                .claim("tv", p.tokenVersion())
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(props.accessTtl())))
                .issuer(ISSUER)
                .audience(AUDIENCE);
        if (p.companyId() != null) {
            claims.claim("cid", p.companyId());
        }
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.HS256).keyID(currentKid).build(), claims.build());
        try {
            jwt.sign(new MACSigner(currentKey));
        } catch (JOSEException e) {
            throw new IllegalStateException("Cannot sign access token", e);
        }
        return jwt.serialize();
    }

    // expiresAt is the token's exp claim: a back office event stream ends with it (security review I4-S L3).
    public record Verified(CurrentPrincipal principal, Instant expiresAt) {}

    public CurrentPrincipal verify(String token) {
        return verifyWithExpiry(token).principal();
    }

    public Verified verifyWithExpiry(String token) {
        try {
            SignedJWT jwt = SignedJWT.parse(token);
            if (!JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm())) {
                throw new BadCredentialsException("Unexpected algorithm");
            }
            byte[] key = currentKid.equals(jwt.getHeader().getKeyID()) ? currentKey : previousKey;
            if (key == null || !jwt.verify(new MACVerifier(key))) {
                throw new BadCredentialsException("Invalid signature");
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            if (!ISSUER.equals(claims.getIssuer())
                    || claims.getAudience() == null
                    || !claims.getAudience().contains(AUDIENCE)) {
                throw new BadCredentialsException("Wrong issuer or audience");
            }
            Date exp = claims.getExpirationTime();
            if (exp == null || !clock.instant().isBefore(exp.toInstant())) {
                throw new CredentialsExpiredException("Access token expired");
            }
            Integer tv = claims.getIntegerClaim("tv");
            String role = claims.getStringClaim("role");
            if (tv == null || role == null) {
                throw new BadCredentialsException("Missing claims");
            }
            return new Verified(
                    new CurrentPrincipal(
                            PrincipalType.valueOf(claims.getStringClaim("typ")),
                            Long.parseLong(claims.getSubject()),
                            role,
                            claims.getLongClaim("cid"),
                            tv),
                    exp.toInstant());
        } catch (ParseException | JOSEException | IllegalArgumentException | NullPointerException e) {
            throw new BadCredentialsException("Malformed token", e);
        }
    }
}
