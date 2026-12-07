package com.danielagapov.spawn.social.api.dto;

import com.danielagapov.spawn.user.api.dto.BaseUserDTO;
import com.danielagapov.spawn.user.api.dto.FriendUser.MinimalFriendDTO;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;


@Getter
@Setter
public class FetchFriendRequestDTO extends AbstractFriendRequestDTO implements Serializable {
    private BaseUserDTO senderUser;
    private int mutualFriendCount;
    // Preview (up to 3) of the mutual friends
    private List<MinimalFriendDTO> mutualFriends = new ArrayList<>();

    public FetchFriendRequestDTO(UUID id, BaseUserDTO senderUser, int mutualFriendCount) {
        super(id);
        this.senderUser = senderUser;
        this.mutualFriendCount = mutualFriendCount;
    }

    public FetchFriendRequestDTO(UUID id, BaseUserDTO senderUser, int mutualFriendCount, List<MinimalFriendDTO> mutualFriends) {
        this(id, senderUser, mutualFriendCount);
        this.mutualFriends = mutualFriends != null ? new ArrayList<>(mutualFriends) : new ArrayList<>();
    }

    public void setMutualFriends(List<MinimalFriendDTO> mutualFriends) {
        this.mutualFriends = mutualFriends != null ? new ArrayList<>(mutualFriends) : new ArrayList<>();
    }


}