// 방 관련 비즈니스 로직 전체
// 방 생성, 참여, 조회, 수정, 나가기 처리

package com.synk.service;

import com.synk.entity.Notification;
import com.synk.service.FcmService;
import com.synk.dto.request.CreateRoomRequest;
import com.synk.dto.request.JoinRoomRequest;
import com.synk.dto.request.UpdateRoomRequest;
import com.synk.dto.response.CreateRoomResponse;
import com.synk.dto.response.InviteResponse;
import com.synk.dto.response.JoinRoomResponse;
import com.synk.dto.response.RoomDetailResponse;
import com.synk.dto.response.RoomEventResponse;
import com.synk.dto.response.RoomMemberResponse;
import com.synk.entity.Room;
import com.synk.entity.RoomBan;
import com.synk.entity.RoomMember;
import com.synk.entity.User;
import com.synk.global.exception.CustomException;
import com.synk.global.exception.ErrorCode;
import com.synk.repository.ChatReactionRepository;
import com.synk.repository.CollageRepository;
import com.synk.repository.CollectionRecordRepository;
import com.synk.repository.MissionRepository;
import com.synk.repository.MissionTemplateRepository;
import com.synk.repository.MissionTimeSlotRepository;
import com.synk.repository.RoomBanRepository;
import com.synk.repository.RoomChatRepository;
import com.synk.repository.RoomMemberRepository;
import com.synk.repository.RoomRepository;
import com.synk.repository.SubmissionRepository;
import com.synk.repository.SynklogRepository;
import com.synk.repository.UserRepository;
import com.synk.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.synk.dto.response.MyRoomsResponse;
import com.synk.entity.Mission;
import com.synk.entity.MissionTemplate;
import com.synk.entity.MissionTimeSlot;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class RoomService {

    private final RoomRepository roomRepository;
    private final RoomMemberRepository roomMemberRepository;
    private final UserRepository userRepository;
    private final MissionRepository missionRepository;
    private final MissionTemplateRepository missionTemplateRepository;
    private final MissionTimeSlotRepository missionTimeSlotRepository;
    private final RoomChatRepository roomChatRepository;
    private final RoomBanRepository roomBanRepository;
    private final ChatReactionRepository chatReactionRepository;
    private final CollageRepository collageRepository;
    private final CollectionRecordRepository collectionRecordRepository;
    private final SubmissionRepository submissionRepository;
    private final SynklogRepository synklogRepository;
    private final FcmService fcmService;
    private final SimpMessagingTemplate messagingTemplate;
    private final JoinAttemptLimiter joinAttemptLimiter;

    @Transactional
    public CreateRoomResponse createRoom(CreateRoomRequest request) {
        User user = getUser();

        String code = RoomCodeGenerator.generateUnique(roomRepository::existsByCode);

        Room room = roomRepository.save(Room.builder()
                .name(request.getName())
                .code(code)
                .thumbnail(request.getThumbnail())
                .owner(user)
                .maxMembers(request.getMaxMembers())
                .dailyMissionCount(request.getDailyMissionCount())
                .missionStartTime(request.getMissionStartTime())
                .missionEndTime(request.getMissionEndTime())
                .build());

        roomMemberRepository.save(RoomMember.builder()
                .user(user)
                .room(room)
                .isOwner(true)
                .build());

        return CreateRoomResponse.from(room);
    }

    @Transactional
    public JoinRoomResponse joinRoom(JoinRoomRequest request) {
        User user = getUser();

        // 초대 코드 반복 대입 방지: 틀린 시도만 횟수에 남긴다
        if (!joinAttemptLimiter.tryAcquire(user.getId())) {
            throw new CustomException(ErrorCode.TOO_MANY_JOIN_ATTEMPTS);
        }
        Room room = roomRepository.findByCode(request.getCode())
                .orElseThrow(() -> new CustomException(ErrorCode.INVALID_INVITE_CODE));
        joinAttemptLimiter.release(user.getId());

        if (roomMemberRepository.existsByUserAndRoom(user, room)) {
            throw new CustomException(ErrorCode.ROOM_ALREADY_JOINED);
        }

        if (roomBanRepository.existsByRoomAndUser(room, user)) {
            throw new CustomException(ErrorCode.ROOM_BANNED);
        }

        int currentMembers = roomMemberRepository.countByRoom(room);
        if (currentMembers >= room.getMaxMembers()) {
            throw new CustomException(ErrorCode.ROOM_FULL);
        }

        roomMemberRepository.save(RoomMember.builder()
                .user(user)
                .room(room)
                .isOwner(false)
                .build());

        // 방이 방금 꽉 찼으면(모두 참여) 첫날 튜토리얼 미션 2개 예약
        if (currentMembers + 1 >= room.getMaxMembers()) {
            scheduleTutorialMissions(room);
        }

        return JoinRoomResponse.from(room);
    }

    /**
     * 방이 처음 꽉 찬 시점부터 +15분, +1시간에 고정 튜토리얼 미션 2개를 발동시킨다.
     * 단 23시 이후면 +1시간이 다음날로 넘어가므로 건너뛰고, 기존대로 다음날 자정 스케줄러에 맡긴다.
     */
    private void scheduleTutorialMissions(Room room) {
        // 이미 미션이 있는 방(재입장 등)이면 재생성하지 않음 — 최초 풀방일 때만
        if (!missionRepository.findByRoom(room).isEmpty()) return;

        ZoneId kst = ZoneId.of("Asia/Seoul");
        LocalTime now = LocalTime.now(kst).withSecond(0).withNano(0);
        LocalDate today = LocalDate.now(kst);

        // 23시 이후면 튜토리얼 스킵 → 기존 로직(다음날 자정 생성)으로 자연 진행
        if (now.getHour() >= 23) {
            log.info("튜토리얼 미션 스킵(23시 이후): roomId={}", room.getId());
            return;
        }

        List<MissionTemplate> tutorials = missionTemplateRepository.findByDescription("튜토리얼").stream()
                .sorted(java.util.Comparator.comparing(MissionTemplate::getId))
                .toList();
        if (tutorials.size() < 2) {
            log.warn("튜토리얼 템플릿 부족 — 미션 예약 취소: roomId={}, count={}", room.getId(), tutorials.size());
            return;
        }

        int[] offsets = {15, 60}; // +15분, +1시간
        for (int i = 0; i < 2; i++) {
            LocalTime slotTime = now.plusMinutes(offsets[i]).withSecond(0).withNano(0);
            MissionTimeSlot slot = missionTimeSlotRepository.findBySlotTime(slotTime)
                    .orElseGet(() -> missionTimeSlotRepository.save(
                            MissionTimeSlot.builder().slotTime(slotTime).build()));

            if (missionRepository.existsByRoomAndDateAndTimeSlot(room, today, slot)) continue;

            missionRepository.save(Mission.builder()
                    .room(room)
                    .missionTemplate(tutorials.get(i))
                    .timeSlot(slot)
                    .date(today)
                    .build());
        }
        log.info("튜토리얼 미션 2개 예약 완료: roomId={}, 발동={}, {}",
                room.getId(), now.plusMinutes(15), now.plusMinutes(60));
    }

    @Transactional(readOnly = true)
    public InviteResponse getInviteInfo(Long roomId) {
        User user = getUser();
        Room room = getRoom(roomId);
        validateMember(user, room);
        return InviteResponse.from(room);
    }

    @Transactional(readOnly = true)
    public RoomDetailResponse getRoomDetail(Long roomId) {
        User user = getUser();
        Room room = getRoom(roomId);
        validateMember(user, room);
        List<RoomMember> members = roomMemberRepository.findByRoom(room);
        return RoomDetailResponse.from(room, members);
    }

    @Transactional
    public void kickMember(Long roomId, Long targetUserId) {
        User user = getUser();
        Room room = getRoom(roomId);
        validateOwner(user, room);
        User targetUser = userRepository.findById(targetUserId)
                .orElseThrow(() -> new CustomException(ErrorCode.USER_NOT_FOUND));
        RoomMember member = roomMemberRepository.findByUserAndRoom(targetUser, room)
                .orElseThrow(() -> new CustomException(ErrorCode.ROOM_ACCESS_DENIED));
        roomMemberRepository.delete(member);
        roomBanRepository.save(RoomBan.builder()
                .room(room)
                .user(targetUser)
                .build());

        // 강퇴 즉시 실시간으로 알림 (당사자 화면에서 바로 강퇴 처리되도록)
        messagingTemplate.convertAndSend(
                "/topic/rooms/" + roomId,
                RoomEventResponse.memberKicked(roomId, targetUserId)
        );
    }

    @Transactional(readOnly = true)
    public List<RoomMemberResponse> getRoomMembers(Long roomId) {
        User user = getUser();
        Room room = getRoom(roomId);
        validateMember(user, room);
        return roomMemberRepository.findByRoom(room).stream()
                .map(RoomMemberResponse::from)
                .toList();
    }

    @Transactional
    public RoomDetailResponse updateRoom(Long roomId, UpdateRoomRequest request) {
        User user = getUser();
        Room room = getRoom(roomId);
        validateOwner(user, room);
        if (request.getMaxMembers() != null && request.getMaxMembers() < roomMemberRepository.countByRoom(room)) {
            throw new CustomException(ErrorCode.ROOM_MAX_BELOW_MEMBERS);
        }
        room.updateSettings(
                request.getName(),
                request.getThumbnail(),
                request.getMaxMembers(),
                request.getDailyMissionCount(),
                request.getMissionStartTime(),
                request.getMissionEndTime()
        );
        List<RoomMember> members = roomMemberRepository.findByRoom(room);
        return RoomDetailResponse.from(room, members);
    }

    // 방별 채팅 알림 on/off 토글 (종 아이콘)
    @Transactional
    public boolean updateChatAlert(Long roomId, boolean enabled) {
        User user = getUser();
        Room room = getRoom(roomId);
        RoomMember member = roomMemberRepository.findByUserAndRoom(user, room)
                .orElseThrow(() -> new CustomException(ErrorCode.ROOM_ACCESS_DENIED));
        member.setChatAlertEnabled(enabled);
        return enabled;
    }

    // 주별 참여율 조회 (월~일 기준). weekOffset 0=이번주, 1=지난주 ...
    @Transactional(readOnly = true)
    public com.synk.dto.response.ParticipationResponse getParticipation(Long roomId, int weekOffset) {
        User user = getUser();
        Room room = getRoom(roomId);
        validateMember(user, room);

        LocalDate today = LocalDate.now();
        LocalDate monday = today.with(java.time.DayOfWeek.MONDAY).minusWeeks(weekOffset);
        LocalDate sunday = monday.plusDays(6);

        List<RoomMember> members = roomMemberRepository.findByRoom(room);

        // 발송된 미션 = 실제로 시작된 미션(PENDING 제외)
        List<Mission> firedMissions = missionRepository.findByRoomAndDateBetween(room, monday, sunday).stream()
                .filter(m -> m.getStatus() != Mission.MissionStatus.PENDING)
                .toList();
        int missionCount = firedMissions.size();

        if (missionCount == 0) {
            return com.synk.dto.response.ParticipationResponse.builder()
                    .averageRate(0)
                    .memberCount(members.size())
                    .missionCount(0)
                    .startDate(monday.toString())
                    .endDate(sunday.toString())
                    .members(java.util.Collections.emptyList())
                    .build();
        }

        // 유저별 완료(SUBMITTED) 미션 수 집계
        java.util.Map<Long, Long> completedByUser = submissionRepository.findByMissionIn(firedMissions).stream()
                .filter(s -> s.getStatus() == com.synk.entity.Submission.SubmissionStatus.SUBMITTED)
                .collect(java.util.stream.Collectors.groupingBy(
                        s -> s.getUser().getId(), java.util.stream.Collectors.counting()));

        List<com.synk.dto.response.ParticipationResponse.MemberParticipation> memberList = members.stream()
                .map(rm -> {
                    int completed = completedByUser.getOrDefault(rm.getUser().getId(), 0L).intValue();
                    int rate = (int) Math.round(completed * 100.0 / missionCount);
                    return com.synk.dto.response.ParticipationResponse.MemberParticipation.builder()
                            .userId(rm.getUser().getId())
                            .name(rm.getUser().getName())
                            .profileImage(rm.getUser().getProfileImage())
                            .completed(completed)
                            .total(missionCount)
                            .rate(rate)
                            .build();
                })
                .sorted(java.util.Comparator.comparingInt(
                        com.synk.dto.response.ParticipationResponse.MemberParticipation::getRate).reversed())
                .toList();

        // 순위 부여 (참여율 동률이면 공동 순위 — 같은 rate면 같은 등수, 다음 등수는 건너뜀)
        List<com.synk.dto.response.ParticipationResponse.MemberParticipation> ranked = new java.util.ArrayList<>();
        int rank = 0;
        int prevRate = Integer.MIN_VALUE;
        int index = 0;
        for (com.synk.dto.response.ParticipationResponse.MemberParticipation mp : memberList) {
            index++;
            if (mp.getRate() != prevRate) {
                rank = index;          // 동률이 아니면 현재 순번을 등수로 (1,1,3,4 방식)
                prevRate = mp.getRate();
            }
            ranked.add(com.synk.dto.response.ParticipationResponse.MemberParticipation.builder()
                    .userId(mp.getUserId()).name(mp.getName()).profileImage(mp.getProfileImage())
                    .completed(mp.getCompleted()).total(mp.getTotal()).rate(mp.getRate())
                    .rank(rank).build());
        }

        int averageRate = ranked.isEmpty() ? 0
                : (int) Math.round(ranked.stream().mapToInt(
                        com.synk.dto.response.ParticipationResponse.MemberParticipation::getRate).average().orElse(0));

        return com.synk.dto.response.ParticipationResponse.builder()
                .averageRate(averageRate)
                .memberCount(members.size())
                .missionCount(missionCount)
                .startDate(monday.toString())
                .endDate(sunday.toString())
                .members(ranked)
                .build();
    }

    @Transactional
    public void leaveRoom(Long roomId) {
        User user = getUser();
        Room room = getRoom(roomId);
        RoomMember member = roomMemberRepository.findByUserAndRoom(user, room)
                .orElseThrow(() -> new CustomException(ErrorCode.ROOM_ACCESS_DENIED));

        boolean wasOwner = member.isOwner();
        roomMemberRepository.delete(member);

        if (wasOwner) {
            // 방장이 나가면 방 자체를 삭제
            deleteRoomCascade(room);
            return;
        }

        // 일반 멤버가 나가면 같은 초대 코드로 재입장 불가 처리
        roomBanRepository.save(RoomBan.builder()
                .room(room)
                .user(user)
                .build());
    }

    @Transactional
    public void deleteRoom(Long roomId) {
        User user = getUser();
        Room room = getRoom(roomId);
        validateOwner(user, room);
        deleteRoomCascade(room);
    }

    // FK 제약 때문에 방을 참조하는 데이터를 자식 → 부모 순서로 먼저 정리한 뒤 방을 삭제
    private void deleteRoomCascade(Room room) {
        chatReactionRepository.deleteAllByChat_Room(room);
        roomChatRepository.deleteAllByRoom(room);
        collectionRecordRepository.deleteAllByRoom(room);
        submissionRepository.deleteAllByRoom(room);
        collageRepository.deleteAllByRoom(room);
        synklogRepository.deleteAllByRoom(room);
        missionRepository.deleteAllByRoom(room);
        roomMemberRepository.deleteAllByRoom(room);
        roomBanRepository.deleteAllByRoom(room);
        roomRepository.delete(room);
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
        if (!roomMemberRepository.existsByUserAndRoom(user, room)) {
            throw new CustomException(ErrorCode.ROOM_ACCESS_DENIED);
        }
    }

    private void validateOwner(User user, Room room) {
        if (!room.getOwner().getId().equals(user.getId())) {
            throw new CustomException(ErrorCode.ROOM_OWNER_REQUIRED);
        }
    }

    @Transactional(readOnly = true)
    public MyRoomsResponse getMyRooms() {
        User user = getUser();
        List<RoomMember> myRooms =
                roomMemberRepository.findByUser(user);

        List<MyRoomsResponse.ActiveRoom> active = new
                java.util.ArrayList<>();
        List<MyRoomsResponse.WaitingRoom> waiting = new
                java.util.ArrayList<>();

        for (RoomMember rm : myRooms) {
            Room room = rm.getRoom();
            int currentMembers =
                    roomMemberRepository.countByRoom(room);

            List<MyRoomsResponse.MemberProfile> profiles =
                    roomMemberRepository.findByRoom(room)
                            .stream()
                            .map(m ->
                                    MyRoomsResponse.MemberProfile.builder()
                                            .userId(m.getUser().getId())
                                            .name(m.getUser().getName())
                                            .profileImage(m.getUser().getProfileImage())
                                            .build())
                            .toList();

            if (currentMembers >= room.getMaxMembers()) {
                List<Mission> missions = missionRepository.findByRoomAndDate(room,
                                java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")));
                int completed = (int) missions.stream()
                        .filter(m -> m.getStatus() ==
                                Mission.MissionStatus.COMPLETED)
                        .count();

                Long lastMessageId = roomChatRepository
                        .findTop1ByRoomOrderByCreatedAtDesc(room)
                        .map(chat -> chat.getId())
                        .orElse(null);

                // 내가 읽은 마지막 메시지 ID보다 최신 메시지가 있을 때만 dot 표시 (본인이 보낸 메시지는 markRead로 이미 반영됨)
                boolean hasUnreadChat = lastMessageId != null
                        && (rm.getLastReadMessageId() == null || lastMessageId > rm.getLastReadMessageId());

                active.add(MyRoomsResponse.ActiveRoom.builder()
                        .id(room.getId())
                        .name(room.getName())
                        .totalMissions(missions.size())
                        .completedMissions(completed)
                        .dailyMissionCount(room.getDailyMissionCount())
                        .isAllCompleted(completed ==
                                missions.size() && !missions.isEmpty())
                        .roomThumbnail(room.getThumbnail())
                        .memberProfiles(profiles)
                        .lastMessageId(lastMessageId)
                        .hasUnreadChat(hasUnreadChat)
                        .build());
            } else {

                waiting.add(MyRoomsResponse.WaitingRoom.builder()
                        .id(room.getId())
                        .name(room.getName())
                        .currentMembers(currentMembers)
                        .maxMembers(room.getMaxMembers())
                        .waitingCount(room.getMaxMembers() - currentMembers)
                        .roomThumbnail(room.getThumbnail())
                        .memberProfiles(profiles)
                        .build());
            }
        }

        return MyRoomsResponse.builder()
                .active(active)
                .waiting(waiting)
                .build();
    }


    @Transactional
    public Long sendTestNotification(Long roomId) {
        Room room = getRoom(roomId);
        // 방 전원에게 미션·푸시를 보내는 기능이라 방장만 허용한다. (방 수정·강퇴·삭제와 같은 기준)
        validateOwner(getUser(), room);

        // 매 테스트마다 완전 랜덤 미션을 새로 생성 (튜토리얼 제외, 현재 사용 중인 활성 미션만)
        List<MissionTemplate> pool = missionTemplateRepository.findByActiveTrueAndDescriptionNot("튜토리얼");
        if (pool.isEmpty()) throw new CustomException(ErrorCode.MISSION_NOT_FOUND);
        MissionTemplate template = pool.get(new java.util.Random().nextInt(pool.size()));

        // 현재 KST 시간에 맞는 슬롯을 찾거나 새로 생성 (deadline = 지금 + 5분 보장)
        LocalTime nowKst = LocalTime.now(ZoneId.of("Asia/Seoul")).withSecond(0).withNano(0);
        MissionTimeSlot slot = missionTimeSlotRepository.findBySlotTime(nowKst)
                .orElseGet(() -> missionTimeSlotRepository.save(
                        MissionTimeSlot.builder().slotTime(nowKst).build()));

        // (room, date, slot) unique 제약 충돌 방지: 비어있는 날짜를 찾을 때까지 하루씩 뒤로
        LocalDate missionDate = LocalDate.now();
        while (missionRepository.existsByRoomAndDateAndTimeSlot(room, missionDate, slot)) {
            missionDate = missionDate.plusDays(1);
        }

        Mission mission = missionRepository.save(Mission.builder()
                .room(room)
                .missionTemplate(template)
                .timeSlot(slot)
                .date(missionDate)
                .build());
        mission.activate();
        missionRepository.save(mission);

        List<RoomMember> members = roomMemberRepository.findByRoom(room);
        for (RoomMember member : members) {
            fcmService.sendAndSave(
                    member.getUser(),
                    Notification.NotificationType.MISSION_START,
                    "🚨 " + room.getName() + " 미션 떴다!",
                    "🔥 " + mission.getMissionTemplate().getTitle() + " · 지금 바로 찍어요!",
                    mission.getId()
            );
        }

        return mission.getId();
    }

}

