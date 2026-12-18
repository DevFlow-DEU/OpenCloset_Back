package DevFlow.OpenCloset_Back.Chat.Service;

import DevFlow.OpenCloset_Back.Board.Repository.BoardRepository;
import DevFlow.OpenCloset_Back.Board.entity.Board;
import DevFlow.OpenCloset_Back.Chat.ChatMessage.Entity.ChatMessage;
import DevFlow.OpenCloset_Back.Chat.ChatMessage.Entity.ChatImage;
import DevFlow.OpenCloset_Back.Chat.ChatMessage.Repository.ChatMessageRepository;
import DevFlow.OpenCloset_Back.Chat.ChatRoom.Entity.ChatRoom;
import DevFlow.OpenCloset_Back.Chat.ChatRoom.Repository.ChatRoomRepository;
import DevFlow.OpenCloset_Back.Chat.dto.res.ChatMessageResponseDto;
import DevFlow.OpenCloset_Back.Chat.dto.res.ChatRoomResponseDto;
import DevFlow.OpenCloset_Back.Chat.dto.res.WearerListResponseDto;
import DevFlow.OpenCloset_Back.Chat.Event.ChatMessageSentEvent;
import DevFlow.OpenCloset_Back.Rental.Service.RentalService;
import DevFlow.OpenCloset_Back.User.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import DevFlow.OpenCloset_Back.Chat.ChatRoom.Repository.ChatRoomRepository.RoomSummary;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChatService {

    private static final int MAX_IMAGE_BYTES = 2 * 1024 * 1024;
    private static final long MAX_IMAGE_PIXELS = 12_000_000;

    private final ChatRoomRepository chatRoomRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final BoardRepository boardRepository;
    private final RentalService rentalService;
    private final ChatAccessService chatAccessService;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * 채팅방 생성 (또는 기존 방 반환)
     * 같은 게시물 + 같은 wearer 조합이면 기존 방을 반환
     */
    @Transactional
    public ChatRoomResponseDto createRoom(Long boardId, User wearer) {
        if (boardId == null || boardId <= 0) {
            throw new IllegalArgumentException("유효한 게시물 ID가 필요합니다.");
        }
        Board board = boardRepository.findByIdForUpdate(boardId)
                .orElseThrow(() -> new IllegalArgumentException("게시물을 찾을 수 없습니다. id=" + boardId));

        User seller = board.getSeller();

        // 본인 게시물에 채팅 불가
        if (seller.getId().equals(wearer.getId())) {
            throw new IllegalArgumentException("본인의 게시물에는 채팅을 걸 수 없습니다.");
        }

        // 이미 존재하는 채팅방이면 반환
        Optional<ChatRoom> existing = chatRoomRepository.findByBoardIdAndWearerId(boardId, wearer.getId());
        if (existing.isPresent()) {
            return toRoomResponseDto(existing.get(), wearer);
        }

        // 새 채팅방 생성
        ChatRoom room = new ChatRoom(board, seller, wearer);
        chatRoomRepository.save(room);

        log.info("채팅방 생성 - roomId: {}, boardId: {}, seller: {}, wearer: {}",
                room.getId(), boardId, seller.getNickname(), wearer.getNickname());

        return toRoomResponseDto(room, wearer);
    }

    /**
     * 내 채팅방 목록 조회
     * 마지막 메시지, 안 읽은 메시지 수 포함
     */
    @Transactional(readOnly = true)
    public List<ChatRoomResponseDto> getMyRooms(User user) {
        List<ChatRoom> rooms = chatRoomRepository.findMyRooms(user.getId());
        if (rooms.isEmpty()) return List.of();
        var summaries = chatRoomRepository.findMySummaries(user.getId()).stream()
                .collect(Collectors.toMap(RoomSummary::getRoomId, summary -> summary));
        return rooms.stream()
                .map(room -> {
                    var summary = summaries.get(room.getId());
                    return toRoomResponseDto(room, user, summary == null ? null : summary.getLastMessage(),
                            summary == null ? 0 : summary.getUnreadCount());
                })
                .toList();
    }

    /**
     * 채팅 메시지 내역 조회
     */
    @Transactional(readOnly = true)
    public List<ChatMessageResponseDto> getMessages(Long roomId, User user) {
        chatAccessService.requireParticipant(roomId, user.getEmail());

        return chatMessageRepository.findByChatRoomIdOrderBySentAtAscIdAsc(roomId).stream()
                .map(this::toMessageResponseDto)
                .toList();
    }

    /**
     * 안 읽은 메시지 읽음 처리
     */
    @Transactional
    public void markAsRead(Long roomId, User user) {
        chatAccessService.requireParticipant(roomId, user.getEmail());

        chatMessageRepository.markAllAsRead(roomId, user.getId());
    }

    /**
     * 게시물별 wearer(빌리려는 사람) 리스트 조회
     * seller만 조회 가능
     */
    @Transactional(readOnly = true)
    public List<WearerListResponseDto> getWearerList(Long boardId, User user) {
        Board board = boardRepository.findById(boardId)
                .orElseThrow(() -> new IllegalArgumentException("게시물을 찾을 수 없습니다. id=" + boardId));

        if (!board.getSeller().getId().equals(user.getId())) {
            throw new IllegalArgumentException("게시물의 판매자(seller)만 wearer 목록을 조회할 수 있습니다.");
        }

        List<ChatRoom> rooms = chatRoomRepository.findByBoardId(boardId);

        return rooms.stream()
                .map(room -> new WearerListResponseDto(
                        room.getId(),
                        room.getWearer().getId(),
                        room.getWearer().getNickname(),
                        room.getWearer().getProfileImage()
                ))
                .toList();
    }

    /**
     * 거래 확정 (buyer 지정)
     * 게시물 상태를 "예약중"으로 변경하고 buyer를 지정
     */
    public void confirmDeal(Long boardId, Long wearerId, User user) {
        rentalService.changeStatus(boardId, "예약중", user, wearerId);
        log.info("거래 확정 - boardId: {}, buyerId: {}", boardId, wearerId);
    }

    /**
     * 메시지 전송 (WebSocket + Redis + MySQL)
     */
    @Transactional
    public ChatMessageResponseDto sendMessage(Long roomId, String senderEmail, String message) {
        if (message == null || message.isBlank() || message.length() > 1000) {
            throw new IllegalArgumentException("메시지는 공백이 아닌 1~1000자여야 합니다.");
        }
        ChatRoom room = chatAccessService.requireParticipant(roomId, senderEmail);
        return saveMessage(room, senderEmail, message, null);
    }

    @Transactional
    public ChatMessageResponseDto sendImage(Long roomId, String senderEmail, MultipartFile file) {
        ChatRoom room = chatAccessService.requireParticipant(roomId, senderEmail);
        return saveMessage(room, senderEmail, "사진", readImage(file));
    }

    @Transactional(readOnly = true)
    public ChatImage getImage(Long roomId, Long messageId, String email) {
        chatAccessService.requireParticipant(roomId, email);
        return chatMessageRepository.findImage(roomId, messageId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "채팅 이미지를 찾을 수 없습니다."));
    }

    private static ChatImage readImage(MultipartFile file) {
        if (file.isEmpty()) {
            throw new IllegalArgumentException("이미지 파일을 선택해주세요.");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "이미지는 2MB 이하여야 합니다.");
        }

        try {
            byte[] content = file.getBytes();
            try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(content))) {
                var readers = ImageIO.getImageReaders(input);
                if (!readers.hasNext()) {
                    throw new IllegalArgumentException("JPEG 또는 PNG 이미지만 보낼 수 있습니다.");
                }
                var reader = readers.next();
                try {
                    String contentType = switch (reader.getFormatName()) {
                        case "JPEG" -> "image/jpeg";
                        case "png" -> "image/png";
                        default -> throw new IllegalArgumentException("JPEG 또는 PNG 이미지만 보낼 수 있습니다.");
                    };
                    reader.setInput(input, true, true);
                    if ((long) reader.getWidth(0) * reader.getHeight(0) > MAX_IMAGE_PIXELS) {
                        throw new IllegalArgumentException("이미지는 1200만 픽셀 이하여야 합니다.");
                    }
                    reader.read(0);
                    return new ChatImage(contentType, content);
                } finally {
                    reader.dispose();
                }
            }
        } catch (IOException ex) {
            throw new IllegalArgumentException("이미지 파일을 읽을 수 없습니다.", ex);
        }
    }

    private ChatMessageResponseDto saveMessage(ChatRoom room, String senderEmail, String message, ChatImage image) {
        User sender = room.getSeller().getEmail().equals(senderEmail) ? room.getSeller() : room.getWearer();

        ChatMessage chatMessage = new ChatMessage(room, sender, message);
        chatMessage.setImage(image);
        chatMessageRepository.save(chatMessage);
        ChatMessageResponseDto responseDto = toMessageResponseDto(chatMessage);
        eventPublisher.publishEvent(new ChatMessageSentEvent(room.getId(), responseDto));
        log.debug("채팅 메시지 저장 - roomId: {}, messageId: {}", room.getId(), responseDto.getMessageId());

        return responseDto;
    }

    // ============================================
    // 내부 헬퍼 메서드
    // ============================================

    private ChatRoomResponseDto toRoomResponseDto(ChatRoom room, User currentUser) {
        // 마지막 메시지
        String lastMessage = chatMessageRepository.findTopByChatRoomIdOrderBySentAtDescIdDesc(room.getId())
                .map(ChatMessage::getMessage)
                .orElse(null);

        // 안 읽은 메시지 수
        int unreadCount = (int) chatMessageRepository
                .countByChatRoomIdAndSenderIdNotAndIsReadFalse(room.getId(), currentUser.getId());

        return toRoomResponseDto(room, currentUser, lastMessage, unreadCount);
    }

    private ChatRoomResponseDto toRoomResponseDto(ChatRoom room, User currentUser,
                                                   String lastMessage, int unreadCount) {
        // 상대방 결정 (내가 seller면 상대방은 wearer, 반대도 마찬가지)
        User opponent = room.getSeller().getId().equals(currentUser.getId())
                ? room.getWearer()
                : room.getSeller();

        // 게시물 이미지 (첫 번째)
        List<String> images = room.getBoard().getFullImageUrls();
        String boardImage = (images != null && !images.isEmpty()) ? images.get(0) : null;

        return new ChatRoomResponseDto(
                room.getId(),
                room.getBoard().getId(),
                room.getBoard().getTitle(),
                boardImage,
                opponent.getNickname(),
                opponent.getProfileImage(),
                lastMessage,
                unreadCount,
                room.getCreatedAt()
        );
    }

    private ChatMessageResponseDto toMessageResponseDto(ChatMessage msg) {
        boolean hasImage = msg.getImage() != null;
        return new ChatMessageResponseDto(
                msg.getId(),
                msg.getSender().getId(),
                msg.getSender().getNickname(),
                msg.getSender().getProfileImage(),
                msg.getMessage(),
                msg.getIsRead(),
                msg.getSentAt(),
                hasImage ? "IMAGE" : "TEXT",
                hasImage ? "/chat/room/" + msg.getChatRoom().getId() + "/messages/" + msg.getId() + "/image" : null
        );
    }
}
