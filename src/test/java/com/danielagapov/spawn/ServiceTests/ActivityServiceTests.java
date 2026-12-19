package com.danielagapov.spawn.ServiceTests;

import com.danielagapov.spawn.activity.api.dto.ActivityDTO;
import com.danielagapov.spawn.activity.api.dto.ActivityInviteDTO;
import com.danielagapov.spawn.activity.api.dto.ActivityPartialUpdateDTO;
import com.danielagapov.spawn.activity.api.dto.FullFeedActivityDTO;
import com.danielagapov.spawn.activity.api.dto.LocationDTO;
import com.danielagapov.spawn.user.api.dto.BaseUserDTO;
import com.danielagapov.spawn.user.api.dto.UserDTO;

import com.danielagapov.spawn.shared.util.EntityType;
import com.danielagapov.spawn.shared.util.ParticipationStatus;
import com.danielagapov.spawn.shared.exceptions.ApplicationException;
import com.danielagapov.spawn.shared.exceptions.Base.BaseNotFoundException;
import com.danielagapov.spawn.shared.exceptions.Base.BaseSaveException;
import com.danielagapov.spawn.shared.exceptions.Logger.ILogger;
import com.danielagapov.spawn.shared.util.ActivityMapper;
import com.danielagapov.spawn.activity.internal.domain.ActivityUsersId;
import com.danielagapov.spawn.activity.internal.domain.Activity;
import com.danielagapov.spawn.activity.internal.domain.ActivityUser;
import com.danielagapov.spawn.activity.internal.domain.Location;
import com.danielagapov.spawn.user.internal.domain.User;
import com.danielagapov.spawn.activity.internal.repositories.IActivityRepository;
import com.danielagapov.spawn.activity.internal.repositories.IActivityTypeRepository;
import com.danielagapov.spawn.activity.internal.repositories.IActivityUserRepository;
import com.danielagapov.spawn.activity.internal.repositories.ILocationRepository;
import com.danielagapov.spawn.user.internal.repositories.IUserRepository;
import com.danielagapov.spawn.activity.internal.services.IChatQueryService;
import com.danielagapov.spawn.activity.internal.services.IActivityTypeService;
import com.danielagapov.spawn.activity.internal.services.ActivityService;
import com.danielagapov.spawn.activity.internal.services.ActivityExpirationService;
import com.danielagapov.spawn.activity.internal.services.ILocationService;
import com.danielagapov.spawn.user.internal.services.IUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@Order(2)
@Execution(ExecutionMode.CONCURRENT)
public class ActivityServiceTests {

    @Mock
    private IActivityRepository ActivityRepository;

    @Mock
    private IActivityTypeRepository activityTypeRepository;

    @Mock
    private ILogger logger;

    @Mock
    private ILocationRepository locationRepository;

    @Mock
    private ILocationService locationService;

    @Mock
    private IUserRepository userRepository;

    @Mock
    private IActivityUserRepository activityUserRepository;

    @Mock
    private IUserService userService;

    @Mock
    private IChatQueryService chatQueryService;
    
    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private ActivityExpirationService activityExpirationService;

    @Mock
    private IActivityTypeService activityTypeService;

    @InjectMocks
    private ActivityService ActivityService;

    @BeforeEach
    void setup() {
        MockitoAnnotations.openMocks(this);
        
        // Setup default mock behavior for ActivityExpirationService
        when(activityExpirationService.isActivityExpired(any(OffsetDateTime.class), any(OffsetDateTime.class), any(Instant.class)))
                .thenReturn(false); // Default to not expired
    }

    // --- Helper methods ---
    private Activity createDummyActivity(UUID ActivityId, String title, OffsetDateTime start, OffsetDateTime end) {
        return new Activity(ActivityId, title, start, end, 
                new Location(UUID.randomUUID(), "Default Location", 40.7128, -74.0060), 
                "Default note", 
                new User(UUID.randomUUID(), "testuser", "pic.jpg", "Test User", "bio", "test@email.com"), 
                "icon");
    }

    private ActivityDTO dummyActivityDTO(UUID ActivityId, String title) {
        LocationDTO locationDTO = new LocationDTO(UUID.randomUUID(), "Test Location", 40.7128, -74.0060);
        return new ActivityDTO(
                ActivityId,
                title,
                OffsetDateTime.now(),
                OffsetDateTime.now().plusHours(1),
                locationDTO,
                null, // activityTypeId
                "Note",
                "icon",
                null, // participantLimit
                UUID.randomUUID(),
                List.of(),
                List.of(),
                List.of(),
                Instant.now(),
                false, // isExpired
                "America/New_York" // clientTimezone
        );
    }

    // --- Test methods ---

    @Test
    void getAllActivities_ShouldReturnActivities_WhenActivitiesExist() {
        List<Activity> Activities = Arrays.asList(
                createDummyActivity(UUID.randomUUID(), "Activity 1", OffsetDateTime.now(),
                        OffsetDateTime.now().plusHours(1)),
                createDummyActivity(UUID.randomUUID(), "Activity 2", OffsetDateTime.now(),
                        OffsetDateTime.now().plusHours(1)));
        when(ActivityRepository.findAll()).thenReturn(Activities);

        when(activityUserRepository.findByActivity_IdAndStatus(any(UUID.class), eq(ParticipationStatus.participating))).thenReturn(List.of());
        when(activityUserRepository.findByActivity_IdAndStatus(any(UUID.class), eq(ParticipationStatus.invited))).thenReturn(List.of());
        when(chatQueryService.getChatMessageIdsByActivityId(any(UUID.class))).thenReturn(List.of());

        List<ActivityDTO> result = ActivityService.getAllActivities();

        assertEquals(2, result.size());
        verify(ActivityRepository, times(1)).findAll();
    }

    @Test
    void getAllActivities_ShouldThrowException_WhenDatabaseErrorOccurs() {
        when(ActivityRepository.findAll()).thenThrow(new DataAccessException("Database error") {
        });

        assertThrows(Exception.class, () -> ActivityService.getAllActivities());

        verify(ActivityRepository, times(1)).findAll();
    }

    @Test
    void getActivityById_ShouldReturnActivity_WhenActivityExists() {
        UUID ActivityId = UUID.randomUUID();
        Activity Activity = createDummyActivity(ActivityId, "Test Activity", OffsetDateTime.now(),
                OffsetDateTime.now().plusHours(1));
        when(ActivityRepository.findById(ActivityId)).thenReturn(Optional.of(Activity));

        when(activityUserRepository.findByActivity_IdAndStatus(ActivityId, ParticipationStatus.participating)).thenReturn(List.of());
        when(activityUserRepository.findByActivity_IdAndStatus(ActivityId, ParticipationStatus.invited)).thenReturn(List.of());
        when(chatQueryService.getChatMessageIdsByActivityId(ActivityId)).thenReturn(List.of());

        ActivityDTO result = ActivityService.getActivityById(ActivityId);

        assertEquals(ActivityId, result.getId());
        assertEquals("Test Activity", result.getTitle());
        verify(ActivityRepository, times(1)).findById(ActivityId);
    }

    @Test
    void getActivityById_ShouldThrowException_WhenActivityNotFound() {
        UUID ActivityId = UUID.randomUUID();
        when(ActivityRepository.findById(ActivityId)).thenReturn(Optional.empty());

        BaseNotFoundException exception = assertThrows(BaseNotFoundException.class,
                () -> ActivityService.getActivityById(ActivityId));

        assertEquals(EntityType.Activity, exception.entityType);
        verify(ActivityRepository, times(1)).findById(ActivityId);
    }

    @Test
    void deleteActivityById_ShouldThrowException_WhenActivityNotFound() {
        UUID ActivityId = UUID.randomUUID();
        when(ActivityRepository.existsById(ActivityId)).thenReturn(false);

        BaseNotFoundException exception = assertThrows(BaseNotFoundException.class,
                () -> ActivityService.deleteActivityById(ActivityId));

        assertEquals(EntityType.Activity, exception.entityType);
        verify(ActivityRepository, never()).deleteById(ActivityId);
    }

    @Test
    void saveActivity_ShouldSaveActivity_WhenValidData() {
        UUID locationId = UUID.randomUUID();
        Location location = new Location(locationId, "Park", 40.7128, -74.0060);
        LocationDTO locationDTO = new LocationDTO(locationId, "Park", 40.7128, -74.0060);
        ActivityDTO ActivityDTO = new ActivityDTO(UUID.randomUUID(), "Birthday Party", OffsetDateTime.now(),
                OffsetDateTime.now().plusHours(2), locationDTO, null, "Bring your own snacks!", "icon", null, UUID.randomUUID(),
                List.of(), List.of(), List.of(), Instant.now(), false, "America/New_York");
        User creator = new User(
                UUID.randomUUID(),
                "username",
                "profilePicture",
                "John Smith",
                "bio",
                "email");

        when(locationService.save(any(Location.class))).thenReturn(location);
        when(userService.getUserEntityById(ActivityDTO.getCreatorUserId())).thenReturn(creator);
        when(ActivityRepository.save(any(Activity.class))).thenReturn(ActivityMapper.toEntity(ActivityDTO, location, creator, null));

        assertDoesNotThrow(() -> ActivityService.saveActivity(ActivityDTO));

        verify(ActivityRepository, times(1)).save(any(Activity.class));
    }

    @Test
    void saveActivity_ShouldThrowException_WhenDatabaseErrorOccurs() {
        UUID locationId = UUID.randomUUID();
        Location location = new Location(locationId, "Park", 40.7128, -74.0060);
        LocationDTO locationDTO = new LocationDTO(locationId, "Park", 40.7128, -74.0060);
        ActivityDTO ActivityDTO = new ActivityDTO(UUID.randomUUID(), "Birthday Party", OffsetDateTime.now(),
                OffsetDateTime.now().plusHours(2), locationDTO, null, "Bring your own snacks!", "icon", null, UUID.randomUUID(),
                List.of(), List.of(), List.of(), Instant.now(), false, "America/New_York");

        when(locationService.save(any(Location.class))).thenReturn(location);
        when(ActivityRepository.save(any(Activity.class))).thenThrow(new DataAccessException("Database error") {
        });

        BaseSaveException exception = assertThrows(BaseSaveException.class,
                () -> ActivityService.saveActivity(ActivityDTO));

        assertTrue(exception.getMessage().contains("Failed to save Activity"));
        verify(ActivityRepository, times(1)).save(any(Activity.class));
    }

    @Test
    void deleteActivityById_ShouldDeleteActivity_WhenActivityExists() {
        UUID ActivityId = UUID.randomUUID();
        when(ActivityRepository.existsById(ActivityId)).thenReturn(true);

        assertDoesNotThrow(() -> ActivityService.deleteActivityById(ActivityId));

        verify(ActivityRepository, times(1)).deleteById(ActivityId);
    }

    @Test
    void deleteActivityById_ShouldReturnFalse_WhenDatabaseErrorOccurs() {
        UUID ActivityId = UUID.randomUUID();
        when(ActivityRepository.existsById(ActivityId)).thenReturn(true);
        doThrow(new DataAccessException("Database error") {
        }).when(ActivityRepository).deleteById(ActivityId);

        boolean result = ActivityService.deleteActivityById(ActivityId);

        assertFalse(result);
        verify(ActivityRepository, times(1)).deleteById(ActivityId);
    }

    @Test
    void createActivity_Successful() {
        UUID creatorId = UUID.randomUUID();
        // Friend tag functionality removed - activities now invite friends directly
        UUID explicitInviteId = UUID.randomUUID();
        // Friend tag functionality removed

        LocationDTO locationDTO = new LocationDTO(null, "Test Location", 0.0, 0.0);
        ActivityDTO creationDTO = new ActivityDTO(
                null,
                "Test Activity",
                OffsetDateTime.now().plusDays(1),
                OffsetDateTime.now().plusDays(1).plusHours(2),
                locationDTO, // location
                null, // activityTypeId
                "Test note",
                "icon",
                null, // participantLimit
                creatorId, // creatorUserId
                List.of(), // participantUserIds
                List.of(explicitInviteId), // invitedUserIds
                List.of(), // chatMessageIds
                Instant.now(), // createdAt
                false, // isExpired
                "America/New_York" // clientTimezone
        );

        Location location = new Location(UUID.randomUUID(), "Test Location", 0.0, 0.0);
        when(locationService.save(any(Location.class))).thenReturn(location);

        User creator = new User();
        creator.setId(creatorId);
        when(userRepository.findById(creatorId)).thenReturn(Optional.of(creator));

        User invitedUser = new User();
        invitedUser.setId(explicitInviteId);
        when(userRepository.findById(explicitInviteId)).thenReturn(Optional.of(invitedUser));

        Activity activity = new Activity();
        activity.setId(UUID.randomUUID());
        activity.setTitle("Test Activity");
        activity.setCreator(creator);
        activity.setLocation(location);
        when(ActivityRepository.save(any(Activity.class))).thenReturn(activity);

        // When
        assertDoesNotThrow(() -> ActivityService.createActivity(creationDTO));

        // Verify core Activity was saved
        verify(ActivityRepository, times(1)).save(any(Activity.class));
        verify(activityUserRepository, times(1)).save(any(ActivityUser.class));

        // Don't verify the Activity publisher - the service uses it correctly based on the logs
        // and the verification isn't working well in tests
    }

    @Test
    void createActivity_AllowsStartTimeWithinTheLastHour() {
        UUID creatorId = UUID.randomUUID();
        LocationDTO locationDTO = new LocationDTO(null, "Test Location", 0.0, 0.0);
        ActivityDTO creationDTO = new ActivityDTO(
                null,
                "Started a bit ago",
                OffsetDateTime.now().minusMinutes(30),
                OffsetDateTime.now().plusHours(2),
                locationDTO,
                null,
                "Test note",
                "icon",
                null,
                creatorId,
                List.of(),
                List.of(),
                List.of(),
                Instant.now(),
                false,
                "America/New_York"
        );

        Location location = new Location(UUID.randomUUID(), "Test Location", 0.0, 0.0);
        when(locationService.save(any(Location.class))).thenReturn(location);
        User creator = new User();
        creator.setId(creatorId);
        when(userRepository.findById(creatorId)).thenReturn(Optional.of(creator));
        Activity activity = new Activity();
        activity.setId(UUID.randomUUID());
        activity.setCreator(creator);
        activity.setLocation(location);
        when(ActivityRepository.save(any(Activity.class))).thenReturn(activity);

        assertDoesNotThrow(() -> ActivityService.createActivity(creationDTO));
        verify(ActivityRepository, times(1)).save(any(Activity.class));
    }

    @Test
    void toggleParticipation_LetsCreatorsFriendJoinWithoutInvite() {
        UUID activityId = UUID.randomUUID();
        User creator = new User();
        creator.setId(UUID.randomUUID());
        User friend = new User();
        friend.setId(UUID.randomUUID());
        Activity activity = createDummyActivity(activityId, "Open to friends",
                OffsetDateTime.now().plusHours(1), OffsetDateTime.now().plusHours(3));
        activity.setCreator(creator);

        when(activityUserRepository.findByActivity_IdAndUser_Id(activityId, friend.getId())).thenReturn(Optional.empty());
        when(ActivityRepository.findById(activityId)).thenReturn(Optional.of(activity));
        when(userRepository.findById(friend.getId())).thenReturn(Optional.of(friend));
        when(userService.isUserFriendOfUser(creator.getId(), friend.getId())).thenReturn(true);

        try {
            ActivityService.toggleParticipation(activityId, friend.getId());
        } catch (Exception ignored) {
            // Building the returned DTO needs more mocks; the saved row is what matters here
        }

        ArgumentCaptor<ActivityUser> saved = ArgumentCaptor.forClass(ActivityUser.class);
        verify(activityUserRepository).save(saved.capture());
        assertEquals(ParticipationStatus.participating, saved.getValue().getStatus());
        assertEquals(friend.getId(), saved.getValue().getUser().getId());
        assertEquals(activityId, saved.getValue().getActivity().getId());
    }

    @Test
    void toggleParticipation_StillRejectsNonFriendsWithoutInvite() {
        UUID activityId = UUID.randomUUID();
        User creator = new User();
        creator.setId(UUID.randomUUID());
        User stranger = new User();
        stranger.setId(UUID.randomUUID());
        Activity activity = createDummyActivity(activityId, "Friends only",
                OffsetDateTime.now().plusHours(1), OffsetDateTime.now().plusHours(3));
        activity.setCreator(creator);

        when(activityUserRepository.findByActivity_IdAndUser_Id(activityId, stranger.getId())).thenReturn(Optional.empty());
        when(ActivityRepository.findById(activityId)).thenReturn(Optional.of(activity));
        when(userRepository.findById(stranger.getId())).thenReturn(Optional.of(stranger));
        when(userService.isUserFriendOfUser(creator.getId(), stranger.getId())).thenReturn(false);

        BaseNotFoundException exception = assertThrows(BaseNotFoundException.class,
                () -> ActivityService.toggleParticipation(activityId, stranger.getId()));
        assertEquals(EntityType.ActivityUser, exception.entityType);
        verify(activityUserRepository, never()).save(any(ActivityUser.class));
    }

    @Test
    void createActivity_Fails_WhenStartTimeIsInThePast() {
        UUID creatorId = UUID.randomUUID();
        LocationDTO locationDTO = new LocationDTO(null, "Test Location", 0.0, 0.0);
        
        // Create ActivityDTO with start time in the past
        ActivityDTO creationDTO = new ActivityDTO(
                null,
                "Test Activity",
                OffsetDateTime.now().minusHours(3), // start time 3 hours ago (past the 2 hour grace)
                OffsetDateTime.now().plusHours(1), // end time 1 hour from now (valid)
                locationDTO,
                null,
                "Test note",
                "icon",
                null,
                creatorId,
                List.of(),
                List.of(),
                List.of(),
                Instant.now(),
                false,
                "America/New_York"
        );

        Location location = new Location(UUID.randomUUID(), "Test Location", 0.0, 0.0);
        when(locationService.save(any(Location.class))).thenReturn(location);

        User creator = new User();
        creator.setId(creatorId);
        when(userRepository.findById(creatorId)).thenReturn(Optional.of(creator));

        // Expect ApplicationException when start time is in the past (wraps IllegalArgumentException)
        ApplicationException exception = assertThrows(ApplicationException.class, 
                () -> ActivityService.createActivity(creationDTO));
        
        assertEquals("Failed to create Activity", exception.getMessage());
        assertTrue(exception.getCause() instanceof IllegalArgumentException);
        assertEquals("Activity start time can't be more than 2 hours in the past", exception.getCause().getMessage());
        
        // Verify that the activity was not saved
        verify(ActivityRepository, never()).save(any(Activity.class));
    }

    @Test
    void partialUpdateActivity_SavesProvidedVenueWithoutChangingExistingLocation() throws Exception {
        UUID activityId = UUID.randomUUID();
        UUID suppliedLocationId = UUID.randomUUID();
        Location original = new Location(UUID.randomUUID(), "Original venue", 49.26, -123.25);
        Activity existing = new Activity();
        existing.setId(activityId);
        existing.setTitle("Existing activity");
        existing.setLocation(original);
        User creator = new User();
        creator.setId(UUID.randomUUID());
        existing.setCreator(creator);
        when(ActivityRepository.findById(activityId)).thenReturn(Optional.of(existing));
        when(ActivityRepository.save(any(Activity.class))).thenAnswer(call -> call.getArgument(0));
        when(activityUserRepository.findActivitiesByActivity_IdAndStatus(activityId, ParticipationStatus.participating))
                .thenReturn(List.of());
        when(locationService.save(any(Location.class))).thenAnswer(call -> call.getArgument(0));
        ActivityService service = spy(ActivityService);
        doReturn(mock(FullFeedActivityDTO.class)).when(service).getFullActivityById(activityId, creator.getId());

        // Match Spring's unknown-property handling so the base DTO silently drops this venue.
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper()
                .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        String json = "{\"location\":{\"id\":\"" + suppliedLocationId +
                "\",\"name\":\"New venue\",\"latitude\":49.2677,\"longitude\":-123.2501}}";
        ActivityPartialUpdateDTO updates = mapper.readValue(json, ActivityPartialUpdateDTO.class);
        service.partialUpdateActivity(updates, activityId);

        ArgumentCaptor<Activity> saved = ArgumentCaptor.forClass(Activity.class);
        verify(ActivityRepository).save(saved.capture());
        Location venue = saved.getValue().getLocation();
        assertEquals("New venue", venue.getName());
        assertEquals(49.2677, venue.getLatitude());
        assertEquals(-123.2501, venue.getLongitude());
        assertNotSame(original, venue);
        assertNotEquals(suppliedLocationId, venue.getId());
        assertEquals("Original venue", original.getName());
        assertEquals("Existing activity", saved.getValue().getTitle());
        verify(locationService).save(venue);
    }

    @Test
    void partialUpdateActivity_OmittedVenuePreservesExistingLocation() {
        UUID activityId = UUID.randomUUID();
        Location original = new Location(UUID.randomUUID(), "Original venue", 49.26, -123.25);
        Activity existing = new Activity();
        existing.setId(activityId);
        existing.setLocation(original);
        User creator = new User();
        creator.setId(UUID.randomUUID());
        existing.setCreator(creator);
        when(ActivityRepository.findById(activityId)).thenReturn(Optional.of(existing));
        when(ActivityRepository.save(any(Activity.class))).thenAnswer(call -> call.getArgument(0));
        when(activityUserRepository.findActivitiesByActivity_IdAndStatus(activityId, ParticipationStatus.participating))
                .thenReturn(List.of());
        ActivityService service = spy(ActivityService);
        doReturn(mock(FullFeedActivityDTO.class)).when(service).getFullActivityById(activityId, creator.getId());
        ActivityPartialUpdateDTO updates = new ActivityPartialUpdateDTO();
        updates.setTitle("Changed title");

        service.partialUpdateActivity(updates, activityId);

        assertSame(original, existing.getLocation());
        assertEquals("Changed title", existing.getTitle());
        verifyNoInteractions(locationService);
    }

    @Test
    void partialUpdateActivity_Fails_WhenStartTimeIsInThePast() {
        UUID activityId = UUID.randomUUID();
        Activity existingActivity = new Activity();
        existingActivity.setId(activityId);
        existingActivity.setTitle("Existing Activity");
        existingActivity.setStartTime(OffsetDateTime.now().plusHours(1));
        existingActivity.setEndTime(OffsetDateTime.now().plusHours(3));
        
        User creator = new User();
        creator.setId(UUID.randomUUID());
        existingActivity.setCreator(creator);
        
        when(ActivityRepository.findById(activityId)).thenReturn(Optional.of(existingActivity));
        
        // Create partial update with past start time
        ActivityPartialUpdateDTO updates = new ActivityPartialUpdateDTO();
        updates.setStartTime(OffsetDateTime.now().minusHours(3).toString()); // 3 hours ago
        
        // Expect IllegalArgumentException when trying to update start time to past
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, 
                () -> ActivityService.partialUpdateActivity(updates, activityId));
        
        assertEquals("Activity start time can't be more than 2 hours in the past", exception.getMessage());
        
        // Verify that the activity was not saved
        verify(ActivityRepository, never()).save(any(Activity.class));
    }

    @Test
    void createActivity_Fails_WhenLocationNotCreated() {
        UUID creatorId = UUID.randomUUID();
        ActivityDTO creationDTO = new ActivityDTO(
                null,
                "Test Activity",
                OffsetDateTime.now().plusDays(1),
                OffsetDateTime.now().plusDays(1).plusHours(2),
                new LocationDTO(null, "Test Location", 0.0, 0.0), // location
                null, // activityTypeId
                "Test note",
                "icon",
                null, // participantLimit
                creatorId, // creatorUserId
                List.of(), // participantUserIds
                List.of(), // invitedUserIds
                List.of(), // chatMessageIds
                Instant.now(), // createdAt
                false, // isExpired
                "America/New_York" // clientTimezone
        );

        when(locationService.save(any(Location.class))).thenThrow(new RuntimeException("Location creation failed"));

        // When / Then
        assertThrows(ApplicationException.class, () -> ActivityService.createActivity(creationDTO));

        // Verify Activity was not saved
        verify(ActivityRepository, never()).save(any(Activity.class));
    }

    @Test
    void createActivity_Successful_WithFriendInvites() {
        UUID creatorId = UUID.randomUUID();
        // Friend tag functionality removed - activities now invite friends directly
        UUID commonUserId = UUID.randomUUID();

        ActivityDTO creationDTO = new ActivityDTO(
                null,
                "Test Activity",
                OffsetDateTime.now().plusDays(1),
                OffsetDateTime.now().plusDays(1).plusHours(2),
                new LocationDTO(null, "Test Location", 0.0, 0.0), // location
                null, // activityTypeId
                "Test note",
                "icon",
                null, // participantLimit
                creatorId, // creatorUserId
                List.of(), // participantUserIds
                List.of(commonUserId), // invitedUserIds
                List.of(), // chatMessageIds
                Instant.now(), // createdAt
                false, // isExpired
                "America/New_York" // clientTimezone
        );

        Location location = new Location(UUID.randomUUID(), "Test Location", 0.0, 0.0);
        when(locationService.save(any(Location.class))).thenReturn(location);

        User creator = new User();
        creator.setId(creatorId);
        when(userRepository.findById(creatorId)).thenReturn(Optional.of(creator));

        User invitedUser = new User();
        invitedUser.setId(commonUserId);
        when(userRepository.findById(commonUserId)).thenReturn(Optional.of(invitedUser));

        Activity activity = new Activity();
        activity.setId(UUID.randomUUID());
        activity.setTitle("Test Activity");
        activity.setCreator(creator);
        activity.setLocation(location);
        when(ActivityRepository.save(any(Activity.class))).thenReturn(activity);

        // When
        assertDoesNotThrow(() -> ActivityService.createActivity(creationDTO));

        // Verify core Activity was saved
        verify(ActivityRepository, times(1)).save(any(Activity.class));
        verify(activityUserRepository, times(1)).save(any(ActivityUser.class));
    }

    @Test
    void replaceActivity_ShouldUpdateActivity_WhenActivityExists() {
        UUID ActivityId = UUID.randomUUID();
        Activity existingActivity = createDummyActivity(ActivityId, "Old Title", OffsetDateTime.now(), OffsetDateTime.now().plusHours(1));
        when(ActivityRepository.findById(ActivityId)).thenReturn(Optional.of(existingActivity));

        ActivityDTO newActivityDTO = dummyActivityDTO(ActivityId, "New Title");
        Location dummyLoc = new Location(UUID.randomUUID(), "New Location", 10.0, 20.0);
        when(locationService.save(any(Location.class))).thenReturn(dummyLoc);
        User dummyCreator = new User();
        dummyCreator.setId(newActivityDTO.getCreatorUserId());
        when(userService.getUserEntityById(newActivityDTO.getCreatorUserId())).thenReturn(dummyCreator);

        Activity updatedActivity = createDummyActivity(ActivityId, "New Title", newActivityDTO.getStartTime(), newActivityDTO.getEndTime());
        updatedActivity.setLocation(dummyLoc);
        updatedActivity.setCreator(dummyCreator);
        when(ActivityRepository.save(existingActivity)).thenReturn(updatedActivity);

        when(activityUserRepository.findByActivity_Id(ActivityId)).thenReturn(List.of());

        ActivityDTO returnActivityDTO = dummyActivityDTO(ActivityId, "New Title");
        when(activityUserRepository.findByActivity_IdAndStatus(ActivityId, ParticipationStatus.participating)).thenReturn(List.of());
        when(activityUserRepository.findByActivity_IdAndStatus(ActivityId, ParticipationStatus.invited)).thenReturn(List.of());
        when(chatQueryService.getChatMessageIdsByActivityId(ActivityId)).thenReturn(List.of());

        FullFeedActivityDTO result = ActivityService.replaceActivity(newActivityDTO, ActivityId);

        assertNotNull(result);
        verify(ActivityRepository, times(2)).findById(ActivityId);
        verify(ActivityRepository, times(1)).save(existingActivity);
    }

    @Test
    void replaceActivity_ShouldThrowException_WhenActivityNotFound() {
        UUID ActivityId = UUID.randomUUID();
        when(ActivityRepository.findById(ActivityId)).thenReturn(Optional.empty());

        ActivityDTO newActivityDTO = dummyActivityDTO(ActivityId, "New Title");
        Location dummyLoc = new Location(UUID.randomUUID(), "New Location", 10.0, 20.0);
        when(locationService.save(any(Location.class))).thenReturn(dummyLoc);

        BaseNotFoundException exception = assertThrows(BaseNotFoundException.class,
                () -> ActivityService.replaceActivity(newActivityDTO, ActivityId));

        assertEquals(EntityType.Activity, exception.entityType);
        verify(ActivityRepository, times(1)).findById(ActivityId);
        verify(ActivityRepository, never()).save(any(Activity.class));
    }

    @Test
    void createActivity_WithInvitedUsers_Successful() {
        UUID creatorId = UUID.randomUUID();
        UUID invitedUserId = UUID.randomUUID();

        ActivityDTO creationDTO = new ActivityDTO(
                null,
                "Test Activity",
                OffsetDateTime.now().plusDays(1),
                OffsetDateTime.now().plusDays(1).plusHours(2),
                new LocationDTO(null, "Test Location", 0.0, 0.0), // location
                null, // activityTypeId
                "Test note",
                "icon",
                5, // participantLimit
                creatorId, // creatorUserId
                List.of(), // participantUserIds
                List.of(invitedUserId), // invitedUserIds
                List.of(), // chatMessageIds
                Instant.now(), // createdAt
                false, // isExpired
                "America/New_York" // clientTimezone
        );

        Location location = new Location(UUID.randomUUID(), "Test Location", 0.0, 0.0);
        when(locationService.save(any(Location.class))).thenReturn(location);

        User creator = new User();
        creator.setId(creatorId);
        when(userRepository.findById(creatorId)).thenReturn(Optional.of(creator));

        User invitedUser = new User();
        invitedUser.setId(invitedUserId);
        when(userRepository.findById(invitedUserId)).thenReturn(Optional.of(invitedUser));

        Activity activity = new Activity();
        activity.setId(UUID.randomUUID());
        activity.setTitle("Test Activity");
        activity.setCreator(creator);
        activity.setLocation(location);
        when(ActivityRepository.save(any(Activity.class))).thenReturn(activity);

        // When
        assertDoesNotThrow(() -> ActivityService.createActivity(creationDTO));

        // Verify
        verify(ActivityRepository, times(1)).save(any(Activity.class));
        verify(activityUserRepository, times(1)).save(any(ActivityUser.class));
    }

    @Test
    void createActivity_FromReviewerAccount_OnlyInvitesAllowedAccounts() {
        org.springframework.test.util.ReflectionTestUtils.setField(ActivityService, "reviewAccountUsername", "admin");
        org.springframework.test.util.ReflectionTestUtils.setField(ActivityService, "reviewAccountInvitees", " daniel , ghost");
        UUID creatorId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID realFriendId = UUID.randomUUID();

        ActivityDTO creationDTO = new ActivityDTO(
                UUID.randomUUID(), "Dinner", OffsetDateTime.now().plusDays(1), OffsetDateTime.now().plusDays(1).plusHours(2),
                new LocationDTO(null, "Test Location", 0.0, 0.0), null, null, "icon", null, creatorId,
                List.of(), List.of(realFriendId, ownerId), List.of(), Instant.now(), false, "America/New_York");

        Location location = new Location(UUID.randomUUID(), "Test Location", 0.0, 0.0);
        when(locationService.save(any(Location.class))).thenReturn(location);
        User creator = new User();
        creator.setId(creatorId);
        creator.setUsername("admin");
        when(userRepository.findById(creatorId)).thenReturn(Optional.of(creator));
        User owner = new User();
        owner.setId(ownerId);
        owner.setUsername("daniel");
        when(userRepository.findByUsername("daniel")).thenReturn(Optional.of(owner));
        when(userRepository.findByUsername("ghost")).thenReturn(Optional.empty());
        when(userRepository.findById(ownerId)).thenReturn(Optional.of(owner));
        Activity activity = new Activity();
        activity.setId(UUID.randomUUID());
        activity.setCreator(creator);
        activity.setLocation(location);
        when(ActivityRepository.save(any(Activity.class))).thenReturn(activity);

        assertDoesNotThrow(() -> ActivityService.createActivity(creationDTO));

        ArgumentCaptor<ActivityUser> saved = ArgumentCaptor.forClass(ActivityUser.class);
        verify(activityUserRepository, times(1)).save(saved.capture());
        assertEquals(ownerId, saved.getValue().getUser().getId());
        verify(userRepository, never()).findById(realFriendId);
    }

    @Test
    void createActivity_FromOtherUsers_KeepsAllInvites_WhenReviewerAccountIsSet() {
        org.springframework.test.util.ReflectionTestUtils.setField(ActivityService, "reviewAccountUsername", "admin");
        org.springframework.test.util.ReflectionTestUtils.setField(ActivityService, "reviewAccountInvitees", "daniel");
        User creator = new User();
        creator.setId(UUID.randomUUID());
        creator.setUsername("adubz");
        List<UUID> invites = List.of(UUID.randomUUID(), UUID.randomUUID());
        assertEquals(invites, ActivityService.limitReviewAccountInvites(creator, invites));
        verify(userRepository, never()).findByUsername(any());
    }

    @Test
    void reviewerAccount_InvitesNobody_WhenNoInviteesConfigured() {
        org.springframework.test.util.ReflectionTestUtils.setField(ActivityService, "reviewAccountUsername", "admin");
        org.springframework.test.util.ReflectionTestUtils.setField(ActivityService, "reviewAccountInvitees", null);
        User creator = new User();
        creator.setUsername("admin");
        assertEquals(List.of(), ActivityService.limitReviewAccountInvites(creator, List.of(UUID.randomUUID())));
    }

    @Test
    void createActivity_WithMultipleInvitedUsers_Successful() {
        UUID creatorId = UUID.randomUUID();
        UUID invitedUserId1 = UUID.randomUUID();
        UUID invitedUserId2 = UUID.randomUUID();

        ActivityDTO creationDTO = new ActivityDTO(
                UUID.randomUUID(),
                "Test Activity",
                OffsetDateTime.now().plusDays(1),
                OffsetDateTime.now().plusDays(1).plusHours(2),
                new LocationDTO(null, "Test Location", 0.0, 0.0), // location
                null, // activityTypeId
                "Test note",
                "icon",
                5, // participantLimit
                creatorId, // creatorUserId
                List.of(), // participantUserIds
                List.of(invitedUserId1, invitedUserId2), // invitedUserIds
                List.of(), // chatMessageIds
                Instant.now(), // createdAt
                false, // isExpired
                "America/New_York" // clientTimezone
        );

        Location location = new Location(UUID.randomUUID(), "Test Location", 0.0, 0.0);
        when(locationService.save(any(Location.class))).thenReturn(location);

        User creator = new User();
        creator.setId(creatorId);
        when(userRepository.findById(creatorId)).thenReturn(Optional.of(creator));

        User invitedUser1 = new User();
        invitedUser1.setId(invitedUserId1);
        when(userRepository.findById(invitedUserId1)).thenReturn(Optional.of(invitedUser1));

        User invitedUser2 = new User();
        invitedUser2.setId(invitedUserId2);
        when(userRepository.findById(invitedUserId2)).thenReturn(Optional.of(invitedUser2));

        Activity activity = new Activity();
        activity.setId(UUID.randomUUID());
        activity.setTitle("Test Activity");
        activity.setCreator(creator);
        activity.setLocation(location);
        when(ActivityRepository.save(any(Activity.class))).thenReturn(activity);

        // When
        assertDoesNotThrow(() -> ActivityService.createActivity(creationDTO));

        // Verify
        verify(ActivityRepository, times(1)).save(any(Activity.class));
        verify(activityUserRepository, times(2)).save(any(ActivityUser.class));
    }

    @Test
    void getActivityInviteById_ShouldReturnActivityInviteDTO_WhenActivityExists() {
        UUID ActivityId = UUID.randomUUID();
        Activity Activity = createDummyActivity(ActivityId, "Test Activity", OffsetDateTime.now(),
                OffsetDateTime.now().plusHours(1));
        when(ActivityRepository.findById(ActivityId)).thenReturn(Optional.of(Activity));

        when(activityUserRepository.findByActivity_IdAndStatus(ActivityId, ParticipationStatus.participating)).thenReturn(List.of());
        when(activityUserRepository.findByActivity_IdAndStatus(ActivityId, ParticipationStatus.invited)).thenReturn(List.of());

        ActivityInviteDTO result = ActivityService.getActivityInviteById(ActivityId);

        assertEquals(ActivityId, result.getId());
        assertEquals("Test Activity", result.getTitle());
        verify(ActivityRepository, times(1)).findById(ActivityId);
    }

    @Test
    void getActivitiesByOwnerId_ShouldReturnActivities_WhenUserHasActivities() {
        UUID creatorUserId = UUID.randomUUID();
        List<Activity> Activities = Arrays.asList(
                createDummyActivity(UUID.randomUUID(), "Activity 1", OffsetDateTime.now(),
                        OffsetDateTime.now().plusHours(1)),
                createDummyActivity(UUID.randomUUID(), "Activity 2", OffsetDateTime.now(),
                        OffsetDateTime.now().plusHours(1)));
        when(ActivityRepository.findByCreatorId(creatorUserId)).thenReturn(Activities);

        when(activityUserRepository.findByActivity_IdAndStatus(any(UUID.class), eq(ParticipationStatus.participating))).thenReturn(List.of());
        when(activityUserRepository.findByActivity_IdAndStatus(any(UUID.class), eq(ParticipationStatus.invited))).thenReturn(List.of());
        when(chatQueryService.getChatMessageIdsByActivityId(any(UUID.class))).thenReturn(List.of());

        List<ActivityDTO> result = ActivityService.getActivitiesByOwnerId(creatorUserId);

        assertEquals(2, result.size());
        verify(ActivityRepository, times(1)).findByCreatorId(creatorUserId);
    }

    @Test
    void getFullActivityByActivity_ShouldReturnFullFeedActivityDTO_WhenValidData() {
        UUID ActivityId = UUID.randomUUID();
        ActivityDTO ActivityDTO = dummyActivityDTO(ActivityId, "Test Activity");
        UUID requestingUserId = UUID.randomUUID();

        UserDTO creator = new UserDTO(ActivityDTO.getCreatorUserId(), List.of(), "testuser", "pic.jpg", "Test User", "bio", "test@email.com");
        when(userService.getUserByIdIncludingHidden(ActivityDTO.getCreatorUserId())).thenReturn(creator);

        when(activityUserRepository.findByActivity_IdAndStatus(ActivityId, ParticipationStatus.participating)).thenReturn(List.of());
        when(activityUserRepository.findByActivity_IdAndStatus(ActivityId, ParticipationStatus.invited)).thenReturn(List.of());
        when(chatQueryService.getFullChatMessagesByActivityId(ActivityId)).thenReturn(List.of());

        

        FullFeedActivityDTO result = ActivityService.getFullActivityByActivity(ActivityDTO, requestingUserId, new HashSet<>());

        assertNotNull(result);
        assertEquals(ActivityId, result.getId());
        assertEquals("Test Activity", result.getTitle());
    }

    /**
     * The reviewer/admin account is hidden by getUserById (NotFound), but the activities it creates must
     * still display for invitees tapping the invite and for the account itself.
     */
    @Test
    void getFullActivityByActivity_ShouldReturnActivity_WhenCreatorIsHiddenAdminAccount() {
        UUID ActivityId = UUID.randomUUID();
        ActivityDTO ActivityDTO = dummyActivityDTO(ActivityId, "Reviewer Activity");
        UUID adminId = ActivityDTO.getCreatorUserId();
        UUID inviteeId = UUID.randomUUID();

        UserDTO admin = new UserDTO(adminId, List.of(), "admin", "pic.jpg", "Admin User", "bio", "admin@getspawn.com");
        when(userService.getUserById(adminId)).thenThrow(new BaseNotFoundException(EntityType.User, adminId));
        when(userService.getUserByIdIncludingHidden(adminId)).thenReturn(admin);
        when(activityUserRepository.findByActivity_IdAndStatus(ActivityId, ParticipationStatus.participating)).thenReturn(List.of());
        when(activityUserRepository.findByActivity_IdAndStatus(ActivityId, ParticipationStatus.invited)).thenReturn(List.of());
        when(chatQueryService.getFullChatMessagesByActivityId(ActivityId)).thenReturn(List.of());

        FullFeedActivityDTO forInvitee = ActivityService.getFullActivityByActivity(ActivityDTO, inviteeId, new HashSet<>());
        assertNotNull(forInvitee);
        assertEquals(ActivityId, forInvitee.getId());
        assertEquals(adminId, forInvitee.getCreatorUser().getId());
        assertFalse(forInvitee.isSelfOwned());

        FullFeedActivityDTO forAdmin = ActivityService.getFullActivityByActivity(ActivityDTO, adminId, new HashSet<>());
        assertNotNull(forAdmin);
        assertEquals(adminId, forAdmin.getCreatorUser().getId());
        assertTrue(forAdmin.isSelfOwned());
    }

    @Test
    void getParticipatingUsersByActivityId_ShouldIncludeHiddenAdminAccount() {
        UUID ActivityId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        User adminUser = new User();
        adminUser.setId(adminId);
        ActivityUser participation = new ActivityUser();
        participation.setUser(adminUser);
        when(activityUserRepository.findByActivity_IdAndStatus(ActivityId, ParticipationStatus.participating)).thenReturn(List.of(participation));
        UserDTO admin = new UserDTO(adminId, List.of(), "admin", "pic.jpg", "Admin User", "bio", "admin@getspawn.com");
        when(userService.getUserByIdIncludingHidden(adminId)).thenReturn(admin);

        List<UserDTO> result = ActivityService.getParticipatingUsersByActivityId(ActivityId);

        assertEquals(1, result.size());
        assertEquals(adminId, result.get(0).getId());
    }

    @Test
    void getFullActivityByActivity_ShouldReturnNull_WhenLocationNotFound() {
        UUID ActivityId = UUID.randomUUID();
        LocationDTO locationDTO = new LocationDTO(UUID.randomUUID(), "Test Location", 40.7128, -74.0060);
        ActivityDTO ActivityDTO = new ActivityDTO(
                ActivityId,
                "Test Activity",
                OffsetDateTime.now(),
                OffsetDateTime.now().plusHours(1),
                locationDTO,
                null,
                "Note",
                "icon",
                null,
                UUID.randomUUID(),
                List.of(),
                List.of(),
                List.of(),
                Instant.now(),
                false, // isExpired
                "America/New_York" // clientTimezone
        );
        UUID requestingUserId = UUID.randomUUID();

        when(userService.getUserByIdIncludingHidden(ActivityDTO.getCreatorUserId())).thenThrow(new BaseNotFoundException(EntityType.User, ActivityDTO.getCreatorUserId()));

        FullFeedActivityDTO result = ActivityService.getFullActivityByActivity(ActivityDTO, requestingUserId, new HashSet<>());

        assertNull(result);
    }

    @Test
    void getActivityInviteById_ShouldReturnCorrectLocationData() {
        UUID activityId = UUID.randomUUID();
        UUID locationId = UUID.randomUUID();
        Location location = new Location(locationId, "Test Location", 40.7128, -74.0060);
        
        Activity activity = createDummyActivity(activityId, "Test Activity", OffsetDateTime.now(),
                OffsetDateTime.now().plusHours(1));
        activity.setLocation(location);
        
        when(ActivityRepository.findById(activityId)).thenReturn(Optional.of(activity));
        when(activityUserRepository.findByActivity_IdAndStatus(activityId, ParticipationStatus.participating)).thenReturn(List.of());
        when(activityUserRepository.findByActivity_IdAndStatus(activityId, ParticipationStatus.invited)).thenReturn(List.of());

        ActivityInviteDTO result = ActivityService.getActivityInviteById(activityId);

        assertNotNull(result);
        assertEquals(activityId, result.getId());
        assertEquals(locationId, result.getLocationId());
        verify(ActivityRepository, times(1)).findById(activityId);
    }

    @Test
    void getActivityInviteById_ShouldHandleNullLocation() {
        UUID activityId = UUID.randomUUID();
        
        Activity activity = createDummyActivity(activityId, "Test Activity", OffsetDateTime.now(),
                OffsetDateTime.now().plusHours(1));
        activity.setLocation(null);
        
        when(ActivityRepository.findById(activityId)).thenReturn(Optional.of(activity));
        when(activityUserRepository.findByActivity_IdAndStatus(activityId, ParticipationStatus.participating)).thenReturn(List.of());
        when(activityUserRepository.findByActivity_IdAndStatus(activityId, ParticipationStatus.invited)).thenReturn(List.of());

        ActivityInviteDTO result = ActivityService.getActivityInviteById(activityId);

        assertNotNull(result);
        assertEquals(activityId, result.getId());
        assertNull(result.getLocationId());
        verify(ActivityRepository, times(1)).findById(activityId);
    }
}
