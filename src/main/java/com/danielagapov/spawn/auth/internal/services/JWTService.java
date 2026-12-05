package com.danielagapov.spawn.auth.internal.services;

import com.danielagapov.spawn.shared.exceptions.Logger.ILogger;
import com.danielagapov.spawn.shared.exceptions.Token.BadTokenException;
import com.danielagapov.spawn.shared.exceptions.Token.TokenNotFoundException;
import com.danielagapov.spawn.user.internal.services.IUserService;
import io.github.cdimascio.dotenv.Dotenv;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.Set;

@Service
// TODO: consider refactor to type hierarchy with AccessToken, RefreshToken, EmailToken extending JWTService
public class JWTService implements IJWTService {
    private final String signingSecret;

    private enum TokenType {ACCESS, REFRESH, EMAIL}

    private static final long ACCESS_TOKEN_EXPIRY = 1000L * 60 * 60 * 24; //  24 hours
    private static final long REFRESH_TOKEN_EXPIRY = 1000L * 60 * 60 * 24 * 60; // 60 days (reduced from 180 days for security)
    private static final long EMAIL_TOKEN_EXPIRY = 1000L * 60 * 60 * 24; // 24 hours
    private final ILogger logger;
    private final IUserService userService;

    public JWTService(
            ILogger logger,
            IUserService userService,
            @Value("${jwt.signing-secret:#{null}}") String configuredSecret
    ) {
        this.logger = logger;
        this.userService = userService;
        
        // Priority: 1) Spring property, 2) Environment variable, 3) .env file
        if (configuredSecret != null && !configuredSecret.isEmpty()) {
            this.signingSecret = configuredSecret;
        } else {
            String envSecret = System.getenv("SIGNING_SECRET");
            if (envSecret != null && !envSecret.isEmpty()) {
                this.signingSecret = envSecret;
            } else {
                Dotenv dotenv = Dotenv.configure().ignoreIfMissing().load();
                this.signingSecret = dotenv.get("SIGNING_SECRET");
            }
        }
    }


    @Override
    public String extractUsername(String token) {
        try {
            return extractClaim(token, Claims::getSubject);
        } catch (ExpiredJwtException e) {
            logger.warn("Token has expired: " + e.getMessage());
            throw e;
        } catch (SignatureException e) {
            logger.warn("Invalid token signature: " + e.getMessage());
            throw e;
        } catch (JwtException e) {
            logger.warn("JWT parsing error: " + e.getMessage());
            throw e;
        } catch (Exception e) {
            logger.error("Unexpected error extracting username: " + e.getMessage());
            throw e;
        }
    }

    @Override
    public boolean isValidToken(String token, UserDetails userDetails) {
        try {
            final String username = extractUsername(token);
            
            // Validate basic token properties
            boolean isUsernameValid = username.equals(userDetails.getUsername());
            boolean isTokenNonExpired = isTokenNonExpired(token);
            boolean isCorrectType = isMatchingTokenType(token, TokenType.ACCESS);
            
            // Additional security validations
            boolean hasValidIssuer = isValidIssuer(token);
            boolean hasValidAudience = isValidAudience(token);
            
            return isUsernameValid && isTokenNonExpired && isCorrectType && hasValidIssuer && hasValidAudience;
        } catch (Exception e) {
            logger.warn("Token validation failed: " + e.getMessage());
            return false;
        }
    }


    @Override
    public String generateAccessToken(String username) {
        logger.info("Generating access token for user: " + username);
        Map<String, Object> claims = makeClaims(TokenType.ACCESS);
        return generateToken(username, ACCESS_TOKEN_EXPIRY, claims);
    }

    @Override
    public String refreshAccessToken(HttpServletRequest request) {
        return refreshTokens(request).accessToken();
    }

    @Override
    public RefreshedTokens refreshTokens(HttpServletRequest request) {
        final String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            throw new TokenNotFoundException("No refresh token found");
        }
        // Extract the JWT token from the Authorization header (removing the "Bearer " prefix)
        final String token = authHeader.substring(7);
        final String subject;
        try {
            subject = extractUsername(token); // This actually extracts the subject, which could be username or email
        } catch (JwtException | IllegalArgumentException e) {
            // Expired, tampered with or malformed: the client has to sign in again, so answer 401 (not 500)
            logger.warn("Refresh token rejected: " + e.getMessage());
            throw new BadTokenException();
        }
        
        if (subject == null) {
            logger.warn("Token subject is null. Token prefix: " + (token != null ? token.substring(0, Math.min(20, token.length())) + "..." : "null"));
            throw new BadTokenException();
        }
        
        // Check if subject corresponds to a user - first try as username, then as email
        boolean userExists = false;
        String usernameForNewToken = null;
        
        if (userService.existsByUsername(subject)) {
            // Subject is a username
            userExists = true;
            usernameForNewToken = subject;
        } else if (userService.existsByEmail(subject)) {
            // Subject is an email (for OAuth users with null usernames)
            userExists = true;
            // For OAuth users, we need to determine what to use for the new token
            try {
                var user = userService.getUserByEmail(subject);
                // Use username if available, otherwise use email
                usernameForNewToken = user.getOptionalUsername().orElse(user.getEmail());
            } catch (Exception e) {
                logger.error("Failed to get user by email: " + subject + ": " + e.getMessage());
                throw new BadTokenException();
            }
        }
        
        if (!userExists) {
            logger.warn("Subject does not correspond to any user entity: " + subject);
            throw new BadTokenException();
        }
        
        if (isTokenNonExpired(token) && isMatchingTokenType(token, TokenType.REFRESH)) {
            // A valid refresh token: grant a new access token and a renewed refresh token
            return new RefreshedTokens(
                    generateAccessToken(usernameForNewToken),
                    generateRefreshToken(usernameForNewToken)
            );
        } else {
            logger.warn("Expired or invalid token type found for subject: " + subject);
            throw new BadTokenException();
        }
    }

    @Override
    public String generateRefreshToken(String username) {
        logger.info("Generating refresh token for user: " + username);
        Map<String, Object> claims = makeClaims(TokenType.REFRESH);
        return generateToken(username, REFRESH_TOKEN_EXPIRY, claims);
    }

    @Override
    public String generateEmailToken(String username) {
        logger.info("Generating email token for user: " + username);
        Map<String, Object> claims = makeClaims(TokenType.EMAIL);
        return generateToken(username, EMAIL_TOKEN_EXPIRY, claims);
    }

    @Override
    public boolean isValidEmailToken(String token) {
        try {
            return isTokenNonExpired(token) && isMatchingTokenType(token, TokenType.EMAIL);
        } catch (Exception e) {
            logger.warn("Email token validation failed: " + e.getMessage());
            return false;
        }
    }


    /* ------------------------------ HELPERS ------------------------------ */

    private String generateToken(String username, long expiry, Map<String, Object> claims) {
        try {
            if (signingSecret == null || signingSecret.trim().isEmpty()) {
                throw new SecurityException("JWT signing secret is not configured");
            }
            
            return Jwts.builder()
                    .header()
                        .type("JWT")
                        .add("alg", "HS256") // Explicitly specify algorithm to prevent algorithm confusion attacks
                    .and()
                    .claims()
                        .add(claims)
                        .subject(username)
                        .issuer("spawn-backend") // Add issuer for additional validation
                        .audience().add("spawn-app").and() // Add audience validation
                        .issuedAt(new Date(System.currentTimeMillis()))
                        .expiration(new Date(System.currentTimeMillis() + expiry))
                    .and()
                    .signWith(getKey(), Jwts.SIG.HS256) // Explicitly specify algorithm
                    .compact();
        } catch (Exception e) {
            logger.error("Error generating JWT token: " + e.getMessage());
            throw e;
        }
    }

    /**
     * Helper method used to extract a particular claim from the payload of a JWT.
     * The parameter claimsResolver, is some helper method from a JWT dependency to extract the claim with correct type
     */
    private <T> T extractClaim(String token, Function<Claims, T> claimsResolver) {
        Claims claims = extractAllClaims(token);
        return claimsResolver.apply(claims);
    }

    /**
     * Extracts the entire payload (i.e. all claims) from the JWT which involves parsing the token
     */
    private Claims extractAllClaims(String token) {
        try {
            return Jwts.parser()
                    .verifyWith(getKey())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
        } catch (JwtException e) {
            logger.warn("JWT parsing error in extractAllClaims: " + e.getMessage());
            throw e;
        } catch (Exception e) {
            logger.error("Unexpected error in extractAllClaims: " + e.getMessage());
            throw e;
        }
    }

    private TokenType extractTokenType(String token) {
        try {
            Claims claims = extractAllClaims(token);
            String typeAsString = (String) claims.get("type");
            return TokenType.valueOf(typeAsString); // returns "type" claim as TokenType
        } catch (IllegalArgumentException e) {
            logger.warn("Invalid token type value: " + e.getMessage());
            throw e;
        } catch (Exception e) {
            logger.warn("Error extracting token type: " + e.getMessage());
            throw e;
        }
    }

    /**
     * Returns whether the token is expired
     */
    private boolean isTokenNonExpired(String token) {
        try {
            return !extractClaim(token, Claims::getExpiration).before(new Date());
        } catch (ExpiredJwtException e) {
            logger.warn("Token has expired: " + e.getMessage());
            return false;
        } catch (Exception e) {
            logger.warn("Error checking token expiration: " + e.getMessage());
            throw e;
        }
    }

    /**
     * This method generates the signing key for a JWT by converting the base64 encoded secret string field
     * into a cryptographic key using HMAC-SHA
     */
    private SecretKey getKey() {
        try {
            final byte[] keyBytes = Decoders.BASE64.decode(signingSecret);
            return Keys.hmacShaKeyFor(keyBytes);
        } catch (Exception e) {
            logger.error("Error generating signing key: " + e.getMessage());
            throw e;
        }
    }

    private Map<String, Object> makeClaims(TokenType type) {
        final Map<String, Object> claims = new HashMap<>();
        claims.put("type", type);
        return claims;
    }

    private boolean isMatchingTokenType(String token, TokenType tokenType) {
        try {
            final TokenType type = extractTokenType(token);
            return type == tokenType;
        } catch (Exception e) {
            logger.warn("Error matching token type: " + e.getMessage());
            return false;
        }
    }

    private boolean isValidIssuer(String token) {
        try {
            Claims claims = extractAllClaims(token);
            String issuer = claims.getIssuer();
            return "spawn-backend".equals(issuer);
        } catch (Exception e) {
            logger.warn("Error validating token issuer: " + e.getMessage());
            return false;
        }
    }

    private boolean isValidAudience(String token) {
        try {
            Claims claims = extractAllClaims(token);
            Set<String> audiences = claims.getAudience();
            return audiences != null && audiences.contains("spawn-app");
        } catch (Exception e) {
            logger.warn("Error validating token audience: " + e.getMessage());
            return false;
        }
    }
}
