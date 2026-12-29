package com.expense.expenseservice.controller;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.bind.annotation.*;

import com.expense.expenseservice.client.UserClient;
import com.expense.expenseservice.dto.BalanceDTO;
import com.expense.expenseservice.dto.UserDTO;
import com.expense.expenseservice.entity.Group;
import com.expense.expenseservice.repository.GroupRepository;
import com.expense.expenseservice.service.ExpenseService;
import com.fasterxml.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/groups")
public class GroupController {

    @Autowired
    private GroupRepository groupRepo;

    @Autowired
    private ExpenseService expenseService;

    @Autowired
    private UserClient userClient;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @PostMapping("/create")
    public ResponseEntity<Group> createGroup(@RequestAttribute Long callerId,
            @RequestBody Map<String, Object> payload) {
        String name = (String) payload.get("name");
        Long adminId = ((Number) payload.get("userId")).longValue();
        expenseService.requireSelf(callerId, adminId);

        Group group = new Group();
        group.setName(name);
        group.setCreatedByUserId(adminId);

        List<Long> memberIds = new ArrayList<>();
        memberIds.add(adminId);

        if (payload.containsKey("memberIds")) {
            List<?> rawIds = (List<?>) payload.get("memberIds");
            for (Object rawId : rawIds) {
                Long memberId = ((Number) rawId).longValue();

                if (!memberIds.contains(memberId)) {
                    memberIds.add(memberId);
                }
            }
        }

        group.setMemberIds(memberIds);
        Group savedGroup = groupRepo.save(group);
        List<UserDTO> members = userClient.getUsersByIds(memberIds);
        UserDTO admin = userClient.getUser(adminId);
        for (UserDTO member : members) {
            if (member.getId().equals(adminId))
                continue;
            String json = objectMapper.createObjectNode()
                    .put("name", member.getName())
                    .put("groupName", savedGroup.getName())
                    .put("addedBy", admin.getName())
                    .put("targetUserId", member.getId())
                    .toString();
            kafkaTemplate.send("group-add-topic", json);
        }
        return ResponseEntity.ok(savedGroup);
    }

    @PostMapping("/{groupId}/addMembers")
    public ResponseEntity<Group> addMembers(@RequestAttribute Long callerId, @PathVariable Long groupId,
            @RequestBody Map<String, String> payload) {
        Group group = expenseService.requireMember(callerId, groupId);

        String email = payload.get("email");
        String name = payload.get("name");

        UserDTO user = userClient.inviteUser(Map.of("email", email, "name", name != null ? name : "Friend"));

        if (!group.getMemberIds().contains(user.getId())) {
            group.getMemberIds().add(user.getId());
        }

        return ResponseEntity.ok(groupRepo.save(group));
    }

    @GetMapping("/user/{userId}")
    public ResponseEntity<List<Group>> getMyGroups(@RequestAttribute Long callerId, @PathVariable Long userId) {
        expenseService.requireSelf(callerId, userId);
        return ResponseEntity.ok(groupRepo.findGroupsByMemberId(userId));
    }

    @GetMapping("/{groupId}")
    public ResponseEntity<Group> getGroup(@RequestAttribute Long callerId, @PathVariable Long groupId) {
        return ResponseEntity.ok(expenseService.requireMember(callerId, groupId));
    }

    @GetMapping("/{groupId}/balances/{userId}")
    public ResponseEntity<List<BalanceDTO>> getGroupBalances(@RequestAttribute Long callerId,
            @PathVariable("groupId") Long groupId, @PathVariable("userId") Long userId) {
        expenseService.requireSelf(callerId, userId);
        expenseService.requireMember(callerId, groupId);
        return ResponseEntity.ok(expenseService.getGroupBalances(groupId, userId));
    }
}