package DevFlow.OpenCloset_Back.Board.Repository;

import DevFlow.OpenCloset_Back.Board.entity.Board;
import DevFlow.OpenCloset_Back.Board.entity.Jewelry;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface JewelryRepossitory extends JpaRepository<Jewelry, Long> {
    @EntityGraph(attributePaths = {"board", "board.images"})
    List<Jewelry> findByBoard_StatusNot(String status);

    void deleteByBoardIn(List<Board> boards);
}
