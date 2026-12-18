package DevFlow.OpenCloset_Back.Board.Repository;

import DevFlow.OpenCloset_Back.Board.entity.Board;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface BoardRepository extends JpaRepository<Board, Long> {
        // 같은 상품의 채팅방 생성, 게시물 수정 및 대여 상태 변경을 직렬화합니다.
        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("select b from Board b where b.id = :id")
        Optional<Board> findByIdForUpdate(@Param("id") Long id);

        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("select b from Board b where b.seller.id = :id or b.buyer.id = :id order by b.id")
        List<Board> lockForWithdrawal(@Param("id") Long id);

        List<Board> findBySeller_Address(String address);

        // The page has already been limited in SQL; load its images without collection-fetch pagination.
        @Query("select distinct b from Board b left join fetch b.images where b.id in :ids")
        List<Board> fetchListImages(@Param("ids") List<Long> ids);

        List<Board> findBySellerId(Long sellerId);

        void deleteBySellerId(Long sellerId);

        @EntityGraph(attributePaths = "images")
        @Query("SELECT b FROM Board b " +
                        "WHERE (:title IS NULL OR LOWER(b.title) LIKE LOWER(CONCAT('%', :title, '%'))) " +
                        "AND (:description IS NULL OR LOWER(b.description) LIKE LOWER(CONCAT('%', :description, '%'))) "
                        +
                        "AND (:size IS NULL OR b.size = :size) " +
                        "AND (:sex IS NULL OR b.sex = :sex) " +
                        "AND (:category IS NULL OR b.category = :category) " +
                        "AND (:minPrice IS NULL OR b.price >= :minPrice) " +
                        "AND (:maxPrice IS NULL OR b.price <= :maxPrice) " +
                        "AND b.status <> '대여완료' AND b.seller.address = :address")
        List<Board> searchBoards(
                        @Param("title") String title,
                        @Param("description") String description,
                        @Param("size") String size,
                        @Param("sex") String sex,
                        @Param("category") String category,
                        @Param("minPrice") Long minPrice,
                        @Param("maxPrice") Long maxPrice,
                        @Param("address") String address,
                        Sort sort);

        // 상태관리: seller의 전체 게시물 조회 (최신순)
        @EntityGraph(attributePaths = {"seller", "buyer", "images"})
        List<Board> findBySellerIdOrderByCreatedAtDesc(Long sellerId);

        // 상태관리: seller의 게시물을 상태별로 조회 (최신순)
        @EntityGraph(attributePaths = {"seller", "buyer", "images"})
        List<Board> findBySellerIdAndStatusOrderByCreatedAtDesc(Long sellerId, String status);

        // Renter 필터: buyer인 게시물 전체 조회 (빌린 것)
        @EntityGraph(attributePaths = {"seller", "buyer", "images"})
        List<Board> findByBuyerIdOrderByCreatedAtDesc(Long buyerId);

        // Renter 필터: buyer인 게시물 상태별 조회
        @EntityGraph(attributePaths = {"seller", "buyer", "images"})
        List<Board> findByBuyerIdAndStatusOrderByCreatedAtDesc(Long buyerId, String status);

}
