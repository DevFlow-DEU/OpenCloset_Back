package DevFlow.OpenCloset_Back.Rental.Repository;

import DevFlow.OpenCloset_Back.Rental.entity.RentalHistory;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface RentalHistoryRepository extends JpaRepository<RentalHistory, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select h from RentalHistory h where h.seller.id = :id or h.buyer.id = :id order by h.boardId")
    List<RentalHistory> lockForWithdrawal(@Param("id") Long id);

    List<RentalHistory> findBySellerId(Long id);
    List<RentalHistory> findByBuyerId(Long id);
}
