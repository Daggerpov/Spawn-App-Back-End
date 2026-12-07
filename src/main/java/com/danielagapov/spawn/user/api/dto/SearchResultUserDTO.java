package com.danielagapov.spawn.user.api.dto;

import com.danielagapov.spawn.shared.util.UserRelationshipType;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.danielagapov.spawn.user.api.dto.FriendUser.MinimalFriendDTO;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@NoArgsConstructor
@Getter
public class SearchResultUserDTO {
    @JsonProperty("user")
    private BaseUserDTO user;
    
    @JsonProperty("relationshipType")
    private UserRelationshipType relationshipType;
    
    @JsonProperty("mutualFriendCount")
    private Integer mutualFriendCount; // Optional, only for recommended friends
    
    @JsonProperty("friendRequestId")
    private UUID friendRequestId; // Optional, only for incoming friend requests

    @JsonProperty("mutualFriends")
    private List<MinimalFriendDTO> mutualFriends = new ArrayList<>(); // Preview (up to 3), only for recommended friends

    public SearchResultUserDTO(BaseUserDTO user, UserRelationshipType relationshipType, Integer mutualFriendCount, UUID friendRequestId) {
        this(user, relationshipType, mutualFriendCount, friendRequestId, new ArrayList<>());
    }

    public SearchResultUserDTO(BaseUserDTO user, UserRelationshipType relationshipType, Integer mutualFriendCount, UUID friendRequestId, List<MinimalFriendDTO> mutualFriends) {
        this.user = user;
        this.relationshipType = relationshipType;
        this.mutualFriendCount = mutualFriendCount;
        this.friendRequestId = friendRequestId;
        this.mutualFriends = mutualFriends != null ? new ArrayList<>(mutualFriends) : new ArrayList<>();
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (obj == null || getClass() != obj.getClass()) return false;
        SearchResultUserDTO other = (SearchResultUserDTO) obj;
        return user.equals(other.user) && 
               relationshipType == other.relationshipType &&
               java.util.Objects.equals(mutualFriendCount, other.mutualFriendCount) &&
               java.util.Objects.equals(friendRequestId, other.friendRequestId) &&
               java.util.Objects.equals(mutualFriends, other.mutualFriends);
    }
} 