package DevFlow.OpenCloset_Back.Rental.Service;

import DevFlow.OpenCloset_Back.Board.Repository.BoardRepository;
import DevFlow.OpenCloset_Back.Board.entity.Board;
import DevFlow.OpenCloset_Back.Chat.ChatRoom.Repository.ChatRoomRepository;
import DevFlow.OpenCloset_Back.User.User_Repository.UserRepository;
import DevFlow.OpenCloset_Back.User.entity.User;
import DevFlow.OpenCloset_Back.Rental.Repository.RentalHistoryRepository;
import DevFlow.OpenCloset_Back.Rental.entity.RentalHistory;
import java.time.LocalDateTime;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RentalService {
    private final BoardRepository boards;
    private final ChatRoomRepository rooms;
    private final UserRepository users;
    private final RentalHistoryRepository histories;

    @Transactional
    public Board changeStatus(Long boardId, String target, User actor, Long buyerId) {
        if (boardId == null || boardId <= 0) {
            throw new IllegalArgumentException("유효한 게시물 ID가 필요합니다.");
        }

        // 잠금 대기 후 읽은 상태로만 전이를 판단한다. 구매자와 상태는 함께 커밋된다.
        Board board = boards.findByIdForUpdate(boardId)
                .orElseThrow(() -> new IllegalArgumentException("게시물을 찾을 수 없습니다. id=" + boardId));
        if (!board.getSeller().getId().equals(actor.getId())) {
            throw new IllegalArgumentException("본인의 게시물만 상태를 변경할 수 있습니다.");
        }

        String current = board.getStatus();
        if ("예약중".equals(current) && "대여가능".equals(target)) {
            cancelReservation(board);
            return board;
        }

        String next = switch (current) {
            case "대여가능" -> "예약중";
            case "예약중" -> "대여중";
            case "대여중" -> "대여완료";
            default -> null;
        };
        if (next == null || !next.equals(target)) {
            throw new IllegalArgumentException("상태 전환이 불가능합니다. 현재: " + current + " → 요청: " + target);
        }

        if ("예약중".equals(next)) {
            board.setBuyer(requireBorrower(boardId, actor.getId(), buyerId));
        }
        board.setStatus(next);
        if ("대여완료".equals(next)) {
            histories.save(new RentalHistory(board, LocalDateTime.now()));
        }
        return board;
    }

    private void cancelReservation(Board board) {
        board.setBuyer(null);
        board.setStatus("대여가능");
    }

    @Transactional
    public void prepareWithdrawal(Long memberId) {
        var affected = boards.lockForWithdrawal(memberId);
        if (affected.stream().anyMatch(board -> "대여중".equals(board.getStatus()))) {
            throw new IllegalArgumentException("대여 중인 상품이 있습니다. 반납 완료 후 탈퇴해 주세요.");
        }

        var records = histories.lockForWithdrawal(memberId);
        var recordedIds = records.stream().map(RentalHistory::getBoardId).collect(Collectors.toSet());
        for (Board board : affected) {
            if ("예약중".equals(board.getStatus())) {
                cancelReservation(board);
            } else if ("대여완료".equals(board.getStatus())) {
                // 이력 도입 전 완료 건은 실제 완료 시각을 알 수 없다.
                if (!recordedIds.contains(board.getId())) {
                    records.add(histories.save(new RentalHistory(board, null)));
                }
                if (board.getBuyer() != null && memberId.equals(board.getBuyer().getId())) {
                    board.setBuyer(null);
                }
            }
        }
        for (RentalHistory record : records) {
            record.detachMember(memberId);
            if (record.getSeller() == null && record.getBuyer() == null) {
                histories.delete(record);
            }
        }
    }

    private User requireBorrower(Long boardId, Long sellerId, Long buyerId) {
        if (buyerId == null || buyerId <= 0) {
            throw new IllegalArgumentException("'예약중' 상태로 변경하려면 유효한 buyerId를 입력해야 합니다.");
        }
        if (sellerId.equals(buyerId)) {
            throw new IllegalArgumentException("본인의 상품을 본인이 대여할 수 없습니다.");
        }
        if (!rooms.existsByBoardIdAndWearerId(boardId, buyerId)) {
            throw new IllegalArgumentException("해당 상품의 채팅 참여자만 대여 상대로 확정할 수 있습니다.");
        }
        return users.findById(buyerId)
                .orElseThrow(() -> new IllegalArgumentException("유저를 찾을 수 없습니다. id=" + buyerId));
    }
}
