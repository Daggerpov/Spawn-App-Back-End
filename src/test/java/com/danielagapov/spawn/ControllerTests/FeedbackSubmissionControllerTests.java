package com.danielagapov.spawn.ControllerTests;

import com.danielagapov.spawn.analytics.api.FeedbackSubmissionController;
import com.danielagapov.spawn.analytics.api.dto.FetchFeedbackSubmissionDTO;
import com.danielagapov.spawn.analytics.api.dto.MyFeedbackDTO;
import com.danielagapov.spawn.analytics.internal.services.IFeedbackSubmissionService;
import com.danielagapov.spawn.shared.exceptions.Logger.ILogger;
import com.danielagapov.spawn.shared.util.AdminAccessChecker;
import com.danielagapov.spawn.shared.util.AuthenticatedUserProvider;
import com.danielagapov.spawn.shared.util.FeedbackStatus;
import com.danielagapov.spawn.shared.util.FeedbackType;
import com.danielagapov.spawn.shared.util.UserStatus;
import com.danielagapov.spawn.user.internal.domain.UserInfo;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Feedback endpoints: everyone's feedback and every status change is admin-only (the ADMIN_USERNAME account that
 * getspawn.com/admin signs in as, or ROLE_ADMIN); signed-in users may only POST and read their own via /mine.
 * Uses the real AdminAccessChecker with a real authenticated principal.
 */
@ExtendWith(MockitoExtension.class)
class FeedbackSubmissionControllerTests {
    private static final String ADMIN_USERNAME = "admin";

    @Mock private IFeedbackSubmissionService service;
    @Mock private ILogger logger;
    @Mock private AuthenticatedUserProvider authenticatedUserProvider;

    private MockMvc mockMvc;
    private final UUID feedbackId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        FeedbackSubmissionController controller = new FeedbackSubmissionController(
                service, logger, new AdminAccessChecker(ADMIN_USERNAME), authenticatedUserProvider);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).setMessageConverters(new org.springframework.http.converter.StringHttpMessageConverter(), jsonConverter()).build();
    }

    /** JSON the way the app serializes it: Spring Boot's ObjectMapper writes dates as ISO-8601 strings. */
    private static MappingJackson2HttpMessageConverter jsonConverter() {
        return new MappingJackson2HttpMessageConverter(new ObjectMapper().findAndRegisterModules()
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void signIn(String username, UserStatus status) {
        UserInfo userInfo = new UserInfo(username, "", status);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(userInfo, null, userInfo.getAuthorities()));
    }

    private FetchFeedbackSubmissionDTO dto() {
        return new FetchFeedbackSubmissionDTO(feedbackId, FeedbackType.BUG, UUID.randomUUID(), "x@example.com", "X", "msg",
                FeedbackStatus.RESOLVED, "note", null, OffsetDateTime.now(), OffsetDateTime.now(), null);
    }

    // ----- admin-only endpoints -----

    @Test
    void getAll_IsForbiddenForRegularUsers() throws Exception {
        signIn("jamie", UserStatus.ACTIVE);

        mockMvc.perform(get("/api/v1/feedback")).andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void getAll_IsForbiddenWhenNotSignedIn() throws Exception {
        mockMvc.perform(get("/api/v1/feedback")).andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void getAll_WorksForTheAdminAccount_WhichIsAnActiveUserInTheDatabase() throws Exception {
        signIn(ADMIN_USERNAME, UserStatus.ACTIVE);
        when(service.getAllFeedbacks()).thenReturn(List.of(dto()));

        mockMvc.perform(get("/api/v1/feedback"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(feedbackId.toString()))
                .andExpect(jsonPath("$[0].resolvedAt").exists());
    }

    @Test
    void getAll_WorksForRoleAdmin() throws Exception {
        signIn("someone-else", UserStatus.ADMIN);
        when(service.getAllFeedbacks()).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/feedback")).andExpect(status().isOk());
    }

    @Test
    void resolve_InProgress_Status_Delete_AreForbiddenForRegularUsers() throws Exception {
        signIn("jamie", UserStatus.ACTIVE);

        mockMvc.perform(put("/api/v1/feedback/resolve/{id}", feedbackId).contentType(org.springframework.http.MediaType.TEXT_PLAIN).content("done")).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/feedback/in-progress/{id}", feedbackId).contentType(org.springframework.http.MediaType.TEXT_PLAIN)).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/feedback/status/{id}", feedbackId).contentType(org.springframework.http.MediaType.TEXT_PLAIN).param("status", "RESOLVED")).andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/feedback/{id}", feedbackId)).andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void adminPortalCalls_KeepWorkingForTheAdminAccount() throws Exception {
        signIn(ADMIN_USERNAME, UserStatus.ACTIVE);
        when(service.updateFeedbackStatus(eq(feedbackId), eq(FeedbackStatus.RESOLVED), any())).thenReturn(dto());
        when(service.markFeedbackInProgress(eq(feedbackId), any())).thenReturn(dto());
        when(service.resolveFeedback(eq(feedbackId), any())).thenReturn(dto());

        mockMvc.perform(put("/api/v1/feedback/status/{id}", feedbackId).contentType(org.springframework.http.MediaType.TEXT_PLAIN).param("status", "RESOLVED")).andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/feedback/in-progress/{id}", feedbackId).contentType(org.springframework.http.MediaType.TEXT_PLAIN)).andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/feedback/resolve/{id}", feedbackId).contentType(org.springframework.http.MediaType.TEXT_PLAIN).content("done")).andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/feedback/{id}", feedbackId)).andExpect(status().isNoContent());

        verify(service).deleteFeedback(feedbackId);
    }

    @Test
    void archiveAndUnarchive_WorkForAdmin() throws Exception {
        signIn(ADMIN_USERNAME, UserStatus.ACTIVE);
        when(service.archiveFeedback(feedbackId)).thenReturn(dto());
        when(service.unarchiveFeedback(feedbackId)).thenReturn(dto());

        mockMvc.perform(put("/api/v1/feedback/archive/{id}", feedbackId)).andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/feedback/unarchive/{id}", feedbackId)).andExpect(status().isOk());

        verify(service).archiveFeedback(feedbackId);
        verify(service).unarchiveFeedback(feedbackId);
    }

    @Test
    void archiveAndUnarchive_AreForbiddenForRegularUsers() throws Exception {
        signIn("someone", UserStatus.ACTIVE);

        mockMvc.perform(put("/api/v1/feedback/archive/{id}", feedbackId)).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/feedback/unarchive/{id}", feedbackId)).andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void adminCheckIsOff_WhenAdminUsernameIsUnset_ExceptForRoleAdmin() throws Exception {
        FeedbackSubmissionController noAdminName = new FeedbackSubmissionController(
                service, logger, new AdminAccessChecker(""), authenticatedUserProvider);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(noAdminName).setMessageConverters(new org.springframework.http.converter.StringHttpMessageConverter(), jsonConverter()).build();
        signIn("", UserStatus.ACTIVE);

        mvc.perform(get("/api/v1/feedback")).andExpect(status().isForbidden());
    }

    // ----- /mine -----

    @Test
    void mine_ReturnsTheCallersOwnFeedback_ForRegularUsers() throws Exception {
        UUID callerId = UUID.randomUUID();
        signIn("jamie", UserStatus.ACTIVE);
        when(authenticatedUserProvider.getCurrentUserId()).thenReturn(Optional.of(callerId));
        when(service.getFeedbackForUser(callerId)).thenReturn(List.of(new MyFeedbackDTO(
                feedbackId, FeedbackType.FEATURE_REQUEST, "Add dark mode", FeedbackStatus.RESOLVED, "Added in 2.10",
                "https://cdn.example.com/f", OffsetDateTime.parse("2026-12-01T10:00:00Z"), OffsetDateTime.parse("2026-12-05T10:00:00Z"))));

        mockMvc.perform(get("/api/v1/feedback/mine"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(feedbackId.toString()))
                .andExpect(jsonPath("$[0].type").value("FEATURE_REQUEST"))
                .andExpect(jsonPath("$[0].status").value("RESOLVED"))
                .andExpect(jsonPath("$[0].resolutionComment").value("Added in 2.10"))
                .andExpect(jsonPath("$[0].imageUrl").value("https://cdn.example.com/f"))
                .andExpect(jsonPath("$[0].submittedAt").value("2026-12-01T10:00:00Z"))
                .andExpect(jsonPath("$[0].resolvedAt").value("2026-12-05T10:00:00Z"))
                .andExpect(jsonPath("$[0].fromUserEmail").doesNotExist());
    }

    @Test
    void mine_IgnoresAnyUserIdTheClientSends() throws Exception {
        UUID callerId = UUID.randomUUID();
        UUID someoneElse = UUID.randomUUID();
        signIn("jamie", UserStatus.ACTIVE);
        when(authenticatedUserProvider.getCurrentUserId()).thenReturn(Optional.of(callerId));
        when(service.getFeedbackForUser(callerId)).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/feedback/mine").param("userId", someoneElse.toString()).param("fromUserId", someoneElse.toString()))
                .andExpect(status().isOk());

        verify(service).getFeedbackForUser(callerId);
        verify(service, never()).getFeedbackForUser(someoneElse);
    }

    @Test
    void mine_IsUnauthorizedWhenNotSignedIn() throws Exception {
        when(authenticatedUserProvider.getCurrentUserId()).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/feedback/mine")).andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    @Test
    void submitFeedback_IsFiledAsTheSignedInCaller_NotTheBodysUserId() throws Exception {
        UUID callerId = UUID.randomUUID();
        UUID someoneElse = UUID.randomUUID();
        when(authenticatedUserProvider.getCurrentUserId()).thenReturn(Optional.of(callerId));
        com.danielagapov.spawn.analytics.api.dto.CreateFeedbackSubmissionDTO dto = new com.danielagapov.spawn.analytics.api.dto.CreateFeedbackSubmissionDTO();
        dto.setFromUserId(someoneElse);
        dto.setMessage("hi");
        org.mockito.ArgumentCaptor<com.danielagapov.spawn.analytics.api.dto.CreateFeedbackSubmissionDTO> sent =
                org.mockito.ArgumentCaptor.forClass(com.danielagapov.spawn.analytics.api.dto.CreateFeedbackSubmissionDTO.class);
        when(service.submitFeedback(sent.capture())).thenReturn(null);

        new FeedbackSubmissionController(service, logger, new AdminAccessChecker(ADMIN_USERNAME), authenticatedUserProvider)
                .submitFeedback(dto);

        org.junit.jupiter.api.Assertions.assertEquals(callerId, sent.getValue().getFromUserId());
    }
}
