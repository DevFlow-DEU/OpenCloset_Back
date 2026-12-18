package DevFlow.OpenCloset_Back.Board.Repository;

import DevFlow.OpenCloset_Back.Board.entity.Bag;
import DevFlow.OpenCloset_Back.Board.entity.Board;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface BagRepository extends JpaRepository<Bag, Long> {
    @EntityGraph(attributePaths = {"board", "board.images"})
    List<Bag> findByBoard_StatusNot(String status);

    void deleteByBoardIn(List<Board> boards);
}
