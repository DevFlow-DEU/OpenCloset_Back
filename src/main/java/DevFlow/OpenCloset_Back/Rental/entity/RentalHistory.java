package DevFlow.OpenCloset_Back.Rental.entity;

import DevFlow.OpenCloset_Back.Board.entity.Board;
import DevFlow.OpenCloset_Back.User.entity.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor
public class RentalHistory {
    // 대여완료는 최종 상태이므로 상품당 한 건. 게시물 삭제 후에도 원래 ID를 보존한다.
    @Id
    private Long boardId;
    @Column(nullable = false)
    private String title;
    private LocalDateTime completedAt;
    private LocalDateTime boardCreatedAt;
    @ManyToOne(fetch = FetchType.LAZY)
    private User seller;
    @ManyToOne(fetch = FetchType.LAZY)
    private User buyer;

    public RentalHistory(Board board, LocalDateTime completedAt) {
        this.boardId = board.getId();
        this.title = board.getTitle();
        this.boardCreatedAt = board.getCreatedAt();
        this.completedAt = completedAt;
        this.seller = board.getSeller();
        this.buyer = board.getBuyer();
    }

    public void detachMember(Long id) {
        if (seller != null && id.equals(seller.getId())) seller = null;
        if (buyer != null && id.equals(buyer.getId())) buyer = null;
    }
}
