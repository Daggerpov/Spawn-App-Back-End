package com.danielagapov.spawn.ServiceTests;

import com.danielagapov.spawn.auth.internal.repositories.IEmailVerificationRepository;
import com.danielagapov.spawn.auth.internal.services.AuthService;
import com.danielagapov.spawn.auth.internal.services.IEmailService;
import com.danielagapov.spawn.auth.internal.services.IJWTService;
import com.danielagapov.spawn.auth.internal.services.IOAuthService;
import com.danielagapov.spawn.shared.exceptions.Base.BaseNotFoundException;
import com.danielagapov.spawn.shared.exceptions.Logger.ILogger;
import com.danielagapov.spawn.shared.util.EntityType;
import com.danielagapov.spawn.user.api.dto.AuthResponseDTO;
import com.danielagapov.spawn.user.internal.domain.User;
import com.danielagapov.spawn.user.internal.services.IUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Date;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Quick sign-in looks the user up from the access token's subject: the username, or the email for OAuth users
 * who haven't picked a username yet.
 */
class AuthServiceQuickSignInTests {
    private IUserService userService;
    private IJWTService jwtService;
    private IOAuthService oauthService;
    private AuthService authService;
    private User user;

    @BeforeEach
    void setUp() {
        userService = mock(IUserService.class);
        jwtService = mock(IJWTService.class);
        oauthService = mock(IOAuthService.class);
        authService = new AuthService(
                userService, jwtService, mock(IEmailService.class), mock(PasswordEncoder.class),
                mock(AuthenticationManager.class), mock(ILogger.class), oauthService, mock(IEmailVerificationRepository.class)
        );

        user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("test@example.com");
        user.setUsername("testuser");
        user.setName("Test User");
        user.setDateCreated(new Date());
        when(oauthService.isOAuthUser(user.getId())).thenReturn(false);
    }

    @Test
    void findsUserByUsername() {
        when(jwtService.extractUsername("token")).thenReturn("testuser");
        when(userService.existsByUsername("testuser")).thenReturn(true);
        when(userService.getUserEntityByUsername("testuser")).thenReturn(user);

        AuthResponseDTO response = authService.getUserByToken("token");

        assertEquals(user.getId(), response.getUser().getId());
        verify(userService, never()).getUserByEmail(anyString());
    }

    @Test
    void fallsBackToEmailForOAuthUserWithoutUsername() {
        user.setUsername(null);
        when(jwtService.extractUsername("token")).thenReturn("test@example.com");
        when(userService.existsByUsername("test@example.com")).thenReturn(false);
        when(userService.getUserByEmail("test@example.com")).thenReturn(user);

        AuthResponseDTO response = authService.getUserByToken("token");

        assertEquals(user.getId(), response.getUser().getId());
        verify(userService, never()).getUserEntityByUsername(anyString());
    }

    @Test
    void throwsNotFoundWhenUserIsGone() {
        when(jwtService.extractUsername("token")).thenReturn("gone@example.com");
        when(userService.existsByUsername("gone@example.com")).thenReturn(false);
        when(userService.getUserByEmail("gone@example.com"))
                .thenThrow(new BaseNotFoundException(EntityType.User, "gone@example.com", "email"));

        assertThrows(BaseNotFoundException.class, () -> authService.getUserByToken("token"));
    }
}
