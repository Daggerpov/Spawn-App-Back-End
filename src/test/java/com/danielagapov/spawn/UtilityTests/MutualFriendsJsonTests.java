package com.danielagapov.spawn.UtilityTests;

import com.danielagapov.spawn.shared.util.UserRelationshipType;
import com.danielagapov.spawn.social.api.dto.FetchFriendRequestDTO;
import com.danielagapov.spawn.user.api.dto.BaseUserDTO;
import com.danielagapov.spawn.user.api.dto.FriendUser.MinimalFriendDTO;
import com.danielagapov.spawn.user.api.dto.FriendUser.RecommendedFriendUserDTO;
import com.danielagapov.spawn.user.api.dto.SearchResultUserDTO;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * JSON shape of the additive mutualFriends field, and its behavior under the Redis cache's
 * ObjectMapper settings (see RedisCacheConfig).
 */
class MutualFriendsJsonTests {

    private final ObjectMapper mapper = new ObjectMapper();
    private final MinimalFriendDTO mutual = new MinimalFriendDTO(UUID.randomUUID(), "priya", "Priya Shah", "pic.jpg");

    @Test
    void recommendedFriendSerializesMutualFriendsAlongsideTheCount() throws Exception {
        RecommendedFriendUserDTO dto = new RecommendedFriendUserDTO(UUID.randomUUID(), "Maya Chen", "maya@example.com", "maya", "bio", null,
                1, 0, UserRelationshipType.RECOMMENDED_FRIEND, null, List.of(mutual));

        JsonNode json = mapper.readTree(mapper.writeValueAsString(dto));

        assertEquals(1, json.get("mutualFriendCount").asInt());
        assertEquals(1, json.get("mutualFriends").size());
        JsonNode first = json.get("mutualFriends").get(0);
        assertEquals(mutual.getId().toString(), first.get("id").asText());
        assertEquals("priya", first.get("username").asText());
        assertEquals("Priya Shah", first.get("name").asText());
        assertEquals("pic.jpg", first.get("profilePicture").asText());
    }

    @Test
    void legacyConstructorsAndNullsGiveAnEmptyListNeverNull() throws Exception {
        RecommendedFriendUserDTO legacy = new RecommendedFriendUserDTO(UUID.randomUUID(), "Maya Chen", "maya@example.com", "maya", "bio", null, 2);
        assertNotNull(legacy.getMutualFriends());
        assertTrue(legacy.getMutualFriends().isEmpty());
        legacy.setMutualFriends(null);
        assertTrue(legacy.getMutualFriends().isEmpty());

        SearchResultUserDTO search = new SearchResultUserDTO(null, UserRelationshipType.FRIEND, null, null);
        assertTrue(search.getMutualFriends().isEmpty());
        assertEquals(0, mapper.readTree(mapper.writeValueAsString(search)).get("mutualFriends").size());

        BaseUserDTO sender = new BaseUserDTO(UUID.randomUUID(), "Sender", "s@example.com", "sender", "bio", null);
        FetchFriendRequestDTO request = new FetchFriendRequestDTO(UUID.randomUUID(), sender, 3);
        assertTrue(request.getMutualFriends().isEmpty());
        assertEquals(3, mapper.readTree(mapper.writeValueAsString(request)).get("mutualFriendCount").asInt());
    }

    @Test
    void searchResultAndFriendRequestCarryTheMutualFriendsPreview() throws Exception {
        BaseUserDTO user = new BaseUserDTO(UUID.randomUUID(), "Maya Chen", "maya@example.com", "maya", "bio", null);
        SearchResultUserDTO search = new SearchResultUserDTO(user, UserRelationshipType.RECOMMENDED_FRIEND, 1, null, List.of(mutual));
        FetchFriendRequestDTO request = new FetchFriendRequestDTO(UUID.randomUUID(), user, 1, List.of(mutual));

        assertEquals("priya", mapper.readTree(mapper.writeValueAsString(search)).get("mutualFriends").get(0).get("username").asText());
        assertEquals("priya", mapper.readTree(mapper.writeValueAsString(request)).get("mutualFriends").get(0).get("username").asText());
    }

    @Test
    void mutualFriendsListIsMutableCopyWithConcreteArrayListForRedisTyping() throws Exception {
        // RedisCacheConfig types collection properties by class name; an immutable List.of(...) would be written as
        // java.util.ImmutableCollections$List12, which cannot be read back. The DTOs copy into an ArrayList.
        ObjectMapper redisStyle = new ObjectMapper();
        redisStyle.activateDefaultTyping(
                BasicPolymorphicTypeValidator.builder().allowIfBaseType(Object.class).build(),
                ObjectMapper.DefaultTyping.OBJECT_AND_NON_CONCRETE,
                JsonTypeInfo.As.PROPERTY);
        RecommendedFriendUserDTO dto = new RecommendedFriendUserDTO(UUID.randomUUID(), "Maya Chen", "maya@example.com", "maya", "bio", null,
                1, 0, UserRelationshipType.RECOMMENDED_FRIEND, null, List.of(mutual));

        String json = redisStyle.writeValueAsString(dto);

        assertTrue(json.contains("java.util.ArrayList"), json);
        assertFalse(json.contains("ImmutableCollections"), json);
    }
}
