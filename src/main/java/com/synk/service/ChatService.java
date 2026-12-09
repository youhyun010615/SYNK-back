// 채팅 메시지 조회, 전송, 리액션 추가 로직

package com.synk.service;

import com.synk.dto.request.AddReactionRequest;
import com.synk.dto.request.SendMessageRequest;
import com.synk.dto.response.ChatMessageResponse;
import com.synk.dto.response.ChatSocketResponse;
import com.synk.entity.*;
import com.synk.global.exception.CustomException;
import com.synk.global.exception.ErrorCode;
import com.synk.repository.*;
import com.synk.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChatService {

    static final int MAX_MESSAGE_LENGTH = 2000;
    static final int MAX_EMOJI_LENGTH = 10;

    private final RoomRepository roomRepository;
    private final RoomMemberRepository roomMemberRepository;
    private final RoomChatRepository roomChatRepository;
    private final ChatReactionRepository chatReactionRepository;
    private final UserRepository userRepository;
    private final MissionRepository missionRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final FcmService fcmService;

    @Transactional
    public ChatMessageResponse getChats(Long roomId) {
        User user = getUser();
        Room room = getRoom(roomId);
        RoomMember member = getMember(user, room);

        List<RoomChat> chats = roomChatRepository.findByRoomOrderByCreatedAtAsc(room);
        int memberCount = roomMemberRepository.countByRoom(room);

        // 채팅 목록을 조회하면 그 시점의 최신 메시지까지 읽은 것으로 처리 (dot 해제용)
        if (!chats.isEmpty()) {
            member.markRead(chats.get(chats.size() - 1).getId());
        }

        List<ChatMessageResponse.MessageInfo> messages =
                chats.stream()
                        .map(chat -> {
                            List<ChatReaction> reactions = chatReactionRepository.findByChat(chat);
                            return ChatMessageResponse.toMessageInfo(chat, user.getId(), reactions);
                        })
                        .toList();

        LocalDate today = LocalDate.now();
        boolean todayMissionCompleted = missionRepository.findByRoomAndDate(room, today)
                .stream()
                .anyMatch(m -> m.getStatus() == Mission.MissionStatus.COMPLETED);

        return ChatMessageResponse.builder()
                .roomName(room.getName())
                .memberCount(memberCount)
                .todayMissionCompleted(todayMissionCompleted)
                .todayMissionDate(today.toString())
                .chatAlertEnabled(member.isChatAlertEnabled())
                .messages(messages)
                .build();
    }

    @Transactional
    public ChatSocketResponse sendMessage(Long roomId, SendMessageRequest request) {
        User user = getUser();
        Room room = getRoom(roomId);
        RoomMember member = getMember(user, room);
        validateContent(request.getContent());

        RoomChat.MessageType messageType = request.getMessageType() != null
                ? request.getMessageType()
                : RoomChat.MessageType.TEXT;

        RoomChat chat = roomChatRepository.save(RoomChat.builder()
                        .room(room)
                        .user(user)
                        .messageType(messageType)
                        .content(request.getContent())
                        .build());

        // 본인이 보낸 메시지는 본인 기준으로는 이미 읽은 것 (dot 안 뜨도록)
        member.markRead(chat.getId());

        ChatSocketResponse response = ChatSocketResponse.builder()
                .messageId(chat.getId())
                .userId(user.getId())
                .userName(user.getName())
                .profileImage(user.getProfileImage())
                .messageType(messageType.name())
                .content(chat.getContent())
                .createdAt(chat.getCreatedAt())
                .build();

        // REST로 보낸 메시지도 WebSocket으로 방 전체에 실시간 브로드캐스트
        messagingTemplate.convertAndSend("/topic/rooms/" + roomId, response);

        // 다른 멤버에게 FCM 푸시 알림 (포그라운드 대응: data 페이로드 포함)
        String truncatedContent = chat.getContent() != null && chat.getContent().length() > 50
                ? chat.getContent().substring(0, 50) + "…"
                : chat.getContent();
        String fcmTitle = room.getName();
        String fcmBody = user.getName() + ": " + truncatedContent;
        Map<String, String> data = Map.of("type", "CHAT", "roomId", String.valueOf(roomId));

        // FCM 푸시 실패가 채팅 전송(트랜잭션)을 롤백시키지 않도록 방어
        try {
            if (!room.isPushEnabled()) return response; // 기존 방(알림 대상 아님)은 푸시하지 않음
            roomMemberRepository.findByRoom(room).stream()
                    .filter(m -> !m.getUser().getId().equals(user.getId()))
                    .filter(RoomMember::isChatAlertEnabled)   // 방별 채팅 알림 끈 멤버 제외
                    .forEach(m -> fcmService.sendDataMessage(
                            m.getUser(),
                            Notification.NotificationType.CHAT,
                            fcmTitle, fcmBody,
                            chat.getId(),
                            data
                    ));
        } catch (Exception e) {
            log.warn("채팅 FCM 푸시 실패(채팅 전송은 정상): messageId={}, error={}", chat.getId(), e.getMessage());
        }

        return response;
    }

    @Transactional
    public ChatSocketResponse sendMessageViaSocket(Long roomId, Long userId, SendMessageRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.USER_NOT_FOUND));
        Room room = getRoom(roomId);
        RoomMember member = getMember(user, room);
        validateContent(request.getContent());

        RoomChat.MessageType messageType = request.getMessageType() != null
                ? request.getMessageType()
                : RoomChat.MessageType.TEXT;

        RoomChat chat = roomChatRepository.save(RoomChat.builder()
                .room(room)
                .user(user)
                .messageType(messageType)
                .content(request.getContent())
                .build());

        member.markRead(chat.getId());

        ChatSocketResponse response = ChatSocketResponse.builder()
                .messageId(chat.getId())
                .userId(user.getId())
                .userName(user.getName())
                .profileImage(user.getProfileImage())
                .messageType(messageType.name())
                .content(chat.getContent())
                .createdAt(chat.getCreatedAt())
                .build();

        // WebSocket 경로도 동일하게 FCM 푸시 발송
        String truncatedContent = chat.getContent() != null && chat.getContent().length() > 50
                ? chat.getContent().substring(0, 50) + "…"
                : chat.getContent();
        String fcmTitle = room.getName();
        String fcmBody = user.getName() + ": " + truncatedContent;
        Map<String, String> data = Map.of("type", "CHAT", "roomId", String.valueOf(roomId));

        // FCM 푸시 실패가 채팅 전송(트랜잭션)을 롤백시키지 않도록 방어
        try {
            if (!room.isPushEnabled()) return response; // 기존 방(알림 대상 아님)은 푸시하지 않음
            roomMemberRepository.findByRoom(room).stream()
                    .filter(m -> !m.getUser().getId().equals(user.getId()))
                    .filter(RoomMember::isChatAlertEnabled)   // 방별 채팅 알림 끈 멤버 제외
                    .forEach(m -> fcmService.sendDataMessage(
                            m.getUser(),
                            Notification.NotificationType.CHAT,
                            fcmTitle, fcmBody,
                            chat.getId(),
                            data
                    ));
        } catch (Exception e) {
            log.warn("채팅 FCM 푸시 실패(채팅 전송은 정상): messageId={}, error={}", chat.getId(), e.getMessage());
        }

        return response;
    }

    @Transactional
    public void addReaction(Long roomId, Long messageId, AddReactionRequest request) {
        User user = getUser();
        Room room = getRoom(roomId);
        validateMember(user, room);
        validateEmoji(request.getEmoji());

        // 주소의 방에 속한 메시지만 허용한다. (다른 방 메시지는 없는 메시지와 같게 응답해 존재 여부를 알리지 않는다)
        RoomChat chat = roomChatRepository.findById(messageId)
                        .filter(c -> c.getRoom().getId().equals(roomId))
                        .orElseThrow(() -> new CustomException(ErrorCode.INVALID_REQUEST));

        chatReactionRepository.save(ChatReaction.builder()
                .chat(chat)
                .user(user)
                .emoji(request.getEmoji())
                .build());
    }

    // 메시지는 비어 있지 않고 길이 제한 안이어야 한다. (DB NOT NULL 오류와 무제한 입력 방지)
    private void validateContent(String content) {
        if (content == null || content.isBlank() || content.length() > MAX_MESSAGE_LENGTH) {
            throw new CustomException(ErrorCode.CHAT_MESSAGE_INVALID);
        }
    }

    // 이모지는 비어 있지 않고 DB 컬럼 길이(varchar 10, 문자 단위) 안이어야 한다.
    private void validateEmoji(String emoji) {
        if (emoji == null || emoji.isBlank() || emoji.codePointCount(0, emoji.length()) > MAX_EMOJI_LENGTH) {
            throw new CustomException(ErrorCode.INVALID_REQUEST);
        }
    }

    private User getUser() {
        Long userId = SecurityUtil.getCurrentUserId();
        return userRepository.findById(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.USER_NOT_FOUND));
    }

    private Room getRoom(Long roomId) {
        return roomRepository.findById(roomId)
                .orElseThrow(() -> new CustomException(ErrorCode.ROOM_NOT_FOUND));
    }

    private void validateMember(User user, Room room) {
        if (!roomMemberRepository.existsByUserAndRoom(user,
                room)) {
            throw new CustomException(ErrorCode.ROOM_ACCESS_DENIED);
        }
    }

    private RoomMember getMember(User user, Room room) {
        return roomMemberRepository.findByUserAndRoom(user, room)
                .orElseThrow(() -> new CustomException(ErrorCode.ROOM_ACCESS_DENIED));
    }
}