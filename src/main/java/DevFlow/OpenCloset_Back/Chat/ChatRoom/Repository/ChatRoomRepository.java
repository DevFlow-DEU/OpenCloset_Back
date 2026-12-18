package DevFlow.OpenCloset_Back.Chat.ChatRoom.Repository;

import DevFlow.OpenCloset_Back.Chat.ChatRoom.Entity.ChatRoom;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ChatRoomRepository extends JpaRepository<ChatRoom, Long> {
    @EntityGraph(attributePaths = {"seller", "wearer", "board.images"})
    @Query("select r from ChatRoom r where r.seller.id = :id or r.wearer.id = :id")
    List<ChatRoom> findMyRooms(@Param("id") Long id);

    interface RoomSummary {
        Long getRoomId();
        String getLastMessage();
        int getUnreadCount();
    }

    @Query(value = """
            select r.id as roomId,
                   (select m.message from chat_message m where m.chat_room_id = r.id
                    order by m.sent_at desc, m.id desc limit 1) as lastMessage,
                   (select count(*) from chat_message m where m.chat_room_id = r.id
                    and m.sender_id <> :id and m.is_read = false) as unreadCount
            from chat_room r where r.seller_id = :id or r.wearer_id = :id
            """, nativeQuery = true)
    List<RoomSummary> findMySummaries(@Param("id") Long id);

    // 내가 참여한 모든 채팅방 (seller이든 wearer이든)
    List<ChatRoom> findBySellerIdOrWearerId(Long sellerId, Long wearerId);

    // 특정 게시물에 대한 모든 채팅방 (= 해당 상품에 관심있는 wearer 리스트)
    List<ChatRoom> findByBoardId(Long boardId);

    // 특정 게시물 + 특정 wearer의 채팅방 (중복 방지)
    Optional<ChatRoom> findByBoardIdAndWearerId(Long boardId, Long wearerId);

    boolean existsByBoardIdAndWearerId(Long boardId, Long wearerId);

    // 회원 탈퇴 시 채팅방 삭제
    void deleteBySellerIdOrWearerId(Long sellerId, Long wearerId);
}

