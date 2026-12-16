package DevFlow.OpenCloset_Back.Board.Service;

import DevFlow.OpenCloset_Back.Board.Repository.*;
import DevFlow.OpenCloset_Back.Board.dto.req.*;
import DevFlow.OpenCloset_Back.Board.dto.res.*;
import DevFlow.OpenCloset_Back.Board.entity.*;
import DevFlow.OpenCloset_Back.Board.Repository.BoardRepository;
import DevFlow.OpenCloset_Back.Board.entity.Board;
import DevFlow.OpenCloset_Back.Rental.Service.RentalService;
import DevFlow.OpenCloset_Back.User.entity.User;
import DevFlow.OpenCloset_Back.Wishlist.Repository.WishlistRepository;
import DevFlow.OpenCloset_Back.Rental.Repository.RentalHistoryRepository;
import DevFlow.OpenCloset_Back.Rental.entity.RentalHistory;
import java.util.Comparator;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@RequiredArgsConstructor
@Service
public class BoardService {

    private final BoardRepository boardRepository;
    private final TopRepository topRepository;
    private final BottomRepository bottomRepository;
    private final OuterRepository outerRepository;
    private final JewelryRepossitory jewelryRepossitory;
    private final One_pieceRepository onePieceRepository;
    private final ShoesRepository shoesRepository;
    private final BagRepository bagRepository;
    private final RentalService rentalService;
    private final RentalHistoryRepository histories;
    private final BoardListRepository boardListRepository;
    private final WishlistRepository wishlistRepository;

    @Transactional(readOnly = true)
    public BoardCursorResponseDto getPosts(User loginUser, String cursor, int size) {
        if (size < 1 || size > 100) {
            throw new IllegalArgumentException("상품 조회 개수는 1~100개여야 합니다.");
        }
        BoardListCursor position = BoardListCursor.decode(cursor);
        List<Board> window = boardListRepository.findWindow(loginUser.getAddress(),
                position == null ? null : position.modifiedAt(), position == null ? null : position.id(), size + 1);
        boolean hasNext = window.size() > size;
        List<Board> page = hasNext ? window.subList(0, size) : window;
        if (page.isEmpty()) return new BoardCursorResponseDto(List.of(), null, false);

        List<Long> ids = page.stream().map(Board::getId).toList();
        boardRepository.fetchListImages(ids);
        Set<Long> wishedIds = wishlistRepository.findWishedBoardIdsIn(loginUser.getId(), ids);
        List<BoardCreateResponsetDto> items = page.stream().map(board -> {
            BoardCreateResponsetDto dto = new BoardCreateResponsetDto(board);
            dto.setIsWished(wishedIds.contains(board.getId()));
            dto.setIsOwner(loginUser.getId().equals(board.getSeller().getId()));
            return dto;
        }).toList();
        Board last = page.get(page.size() - 1);
        String nextCursor = hasNext ? new BoardListCursor(last.getModifiedAt(), last.getId()).encode() : null;
        return new BoardCursorResponseDto(items, nextCursor, hasNext);
    }

    @Transactional(readOnly = true)
    public List<TopsResponseDto> getTops() {
        return topRepository.findAll().stream()
                .filter(entry -> !"대여완료".equals(entry.getBoard().getStatus()))
                .map(TopsResponseDto::new)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<BottomsReponseDto> getBottoms() {
        return bottomRepository.findAll().stream()
                .filter(entry -> !"대여완료".equals(entry.getBoard().getStatus()))
                .map(BottomsReponseDto::new)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<OutherResponseDto> getOuters() {
        return outerRepository.findAll().stream()
                .filter(entry -> !"대여완료".equals(entry.getBoard().getStatus()))
                .map(OutherResponseDto::new)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<One_pieceResponseDto> getOnePieces() {
        return onePieceRepository.findAll().stream()
                .filter(entry -> !"대여완료".equals(entry.getBoard().getStatus()))
                .map(One_pieceResponseDto::new)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<JewelryResponseDto> getJewelry() {
        return jewelryRepossitory.findAll().stream()
                .filter(entry -> !"대여완료".equals(entry.getBoard().getStatus()))
                .map(JewelryResponseDto::new)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ShoesResponseDto> getShoes() {
        return shoesRepository.findAll().stream()
                .filter(entry -> !"대여완료".equals(entry.getBoard().getStatus()))
                .map(ShoesResponseDto::new)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<BagsResponseDto> getBags() {
        return bagRepository.findAll().stream()
                .filter(entry -> !"대여완료".equals(entry.getBoard().getStatus()))
                .map(BagsResponseDto::new)
                .toList();
    }

    @Transactional
    public BoardCreateResponsetDto createBoard(BoardCreateRequestDto req, User seller) throws IOException {
        String profileAddress = seller.getAddress();
        if (profileAddress == null || profileAddress.isBlank() || "주소 미입력".equals(profileAddress.strip())) {
            throw new IllegalArgumentException("상품을 등록하려면 먼저 내 동네를 설정해 주세요.");
        }

        List<MultipartFile> files = req.getImages();
        List<String> imagePaths = new ArrayList<>();

        if (files != null && !files.isEmpty()) {
            String uploadDir = "uploads/boards/";
            Path uploadPath = Paths.get(uploadDir).toAbsolutePath().normalize();

            if (!Files.exists(uploadPath)) {
                Files.createDirectories(uploadPath);
            }

            for (MultipartFile file : files) {
                if (file != null && !file.isEmpty()) {
                    String originalFilename = file.getOriginalFilename();
                    String uniqueFilename = System.currentTimeMillis() + "_" + originalFilename;
                    Path filePath = uploadPath.resolve(uniqueFilename);
                    file.transferTo(filePath.toFile());
                    imagePaths.add("/" + uploadDir + uniqueFilename);
                }
            }
        }

        Board board = new Board(req, imagePaths, seller);
        boardRepository.save(board);

        if (req.getCategory().equals("top")) { // 상의
            Top top = new Top(board);
            topRepository.save(top);
        }
        if (req.getCategory().equals("bottom")) { // 하의
            Bottom bottom = new Bottom(board);
            bottomRepository.save(bottom);
        }
        if (req.getCategory().equals("outer")) { // 아우터
            Outer_ outer = new Outer_(board);
            outerRepository.save(outer);
        }
        if (req.getCategory().equals("jewelry")) { // 주얼리
            Jewelry jewelry = new Jewelry(board);
            jewelryRepossitory.save(jewelry);
        }
        if (req.getCategory().equals("one piece")) { // 원피스
            One_Piece one_piece = new One_Piece(board);
            onePieceRepository.save(one_piece);
        }
        if (req.getCategory().equals("shoes")) {
            Shoes shoes = new Shoes(board);
            shoesRepository.save(shoes);
        }
        if (req.getCategory().equals("bag")) {
            Bag bag = new Bag(board);
            bagRepository.save(bag);
        }

        return new BoardCreateResponsetDto(board);
    }

    @Transactional(readOnly = true)
    public BoardCreateResponsetDto getPost(Long id, User viewer) {
        var board = boardRepository.findById(id);
        if (board.isPresent()) {
            var dto = new BoardCreateResponsetDto(board.get());
            if ("대여완료".equals(dto.getStatus()) && viewer != null
                    && (viewer.getId().equals(dto.getSellerId()) || viewer.getId().equals(dto.getBuyerId()))) {
                histories.findById(id).ifPresent(dto::applyHistory);
            }
            return dto;
        }
        return histories.findById(id)
                .filter(record -> viewer != null && record.getSeller() == null && record.getBuyer() != null
                        && viewer.getId().equals(record.getBuyer().getId()))
                .map(BoardCreateResponsetDto::archived)
                .orElseThrow(() -> new IllegalArgumentException("게시물을 찾을 수 없습니다."));
    }

    // ============================================
    // 상태관리 로직
    // ============================================

    /**
     * 게시물 대여 상태 변경 및 예약 취소
     * 대여가능 → 예약중 (buyerId 필수) → 대여중 → 대여완료
     * 예약 취소는 예약중 → 대여가능
     * 본인(seller)만 변경 가능
     */
    @Transactional
    public BoardCreateResponsetDto updateStatus(Long boardId, String status, User user, Long buyerId) {
        Board board = rentalService.changeStatus(boardId, status, user, buyerId);
        return new BoardCreateResponsetDto(board);
    }

    /**
     * 내 게시물 상태별 필터 조회
     * status가 null이면 전체 조회
     */
    @Transactional(readOnly = true)
    public List<BoardCreateResponsetDto> getMyBoards(User user, String status) {
        List<Board> boards;

        if (status != null && !status.trim().isEmpty()) {
            boards = boardRepository.findBySellerIdAndStatusOrderByCreatedAtDesc(user.getId(), status);
        } else {
            boards = boardRepository.findBySellerIdOrderByCreatedAtDesc(user.getId());
        }

        return rentalList(boards, user.getId(), status, true);
    }

    @Transactional(readOnly = true)
    public List<BoardCreateResponsetDto> getOwnerBoards(User user, String status) {
        return getMyBoards(user, status).stream()
                .filter(dto -> dto.getBuyerId() != null || "대여완료".equals(dto.getStatus()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<BoardCreateResponsetDto> getRenterBoards(User user, String status) {
        List<Board> boards = status == null || status.isBlank()
                ? boardRepository.findByBuyerIdOrderByCreatedAtDesc(user.getId())
                : boardRepository.findByBuyerIdAndStatusOrderByCreatedAtDesc(user.getId(), status);
        return rentalList(boards, user.getId(), status, false);
    }

    private List<BoardCreateResponsetDto> rentalList(List<Board> boards, Long memberId, String status, boolean owner) {
        var items = boards.stream().map(BoardCreateResponsetDto::new).collect(Collectors.toCollection(ArrayList::new));
        if (status != null && !status.isBlank() && !"대여완료".equals(status)) return items;

        var byId = items.stream().collect(Collectors.toMap(BoardCreateResponsetDto::getId, item -> item));
        var records = owner ? histories.findBySellerId(memberId) : histories.findByBuyerId(memberId);
        for (RentalHistory record : records) {
            var item = byId.get(record.getBoardId());
            if (item != null) item.applyHistory(record);
            else if (!owner && record.getSeller() == null) items.add(BoardCreateResponsetDto.archived(record));
        }
        items.sort(Comparator.comparing(BoardCreateResponsetDto::getCreateAt,
                Comparator.nullsLast(Comparator.reverseOrder())));
        return items;
    }

    /**
     * 게시물 수정 (내용, 카테고리, 이미지 등)
     * 본인(seller)만 수정 가능
     */
    @Transactional
    public BoardCreateResponsetDto updateBoard(Long boardId, BoardUpdateRequestDto req, User user) throws IOException {
        // 상품 수정 시 이전 상태와 대여자로 예약 결과를 덮어쓰지 않도록 직렬화한다.
        Board board = boardRepository.findByIdForUpdate(boardId)
                .orElseThrow(() -> new IllegalArgumentException("게시물을 찾을 수 없습니다. id=" + boardId));

        // 본인 게시물인지 확인
        if (!board.getSeller().getId().equals(user.getId())) {
            throw new IllegalArgumentException("본인의 게시물만 수정할 수 있습니다.");
        }

        // 1. 기본 필드 업데이트 (null 또는 빈 값이 아닌 경우에만 부분 수정)
        if (req.getTitle() != null && !req.getTitle().trim().isEmpty()) {
            board.setTitle(req.getTitle());
        }
        if (req.getDescription() != null && !req.getDescription().trim().isEmpty()) {
            board.setDescription(req.getDescription());
        }
        if (req.getSize() != null && !req.getSize().trim().isEmpty()) {
            board.setSize(req.getSize());
        }
        if (req.getSex() != null && !req.getSex().trim().isEmpty()) {
            board.setSex(req.getSex());
        }
        if (req.getLatitude() != null) {
            board.setLatitude(req.getLatitude());
        }
        if (req.getLongitude() != null) {
            board.setLongitude(req.getLongitude());
        }
        if (req.getDetailAddress() != null) {
            board.setDetailAddress(req.getDetailAddress());
        }
        if (req.getPrice() != null) {
            board.setPrice(req.getPrice());
        }
        if (req.getStartDate() != null) {
            board.setStartDate(req.getStartDate());
        }
        if (req.getEndDate() != null) {
            board.setEndDate(req.getEndDate());
        }

        // 2. 이미지 업데이트 (신규 이미지가 들어왔을 때만 교체)
        List<MultipartFile> files = req.getImages();
        if (files != null && !files.isEmpty()) {
            List<String> imagePaths = new ArrayList<>();
            String uploadDir = "uploads/boards/";
            Path uploadPath = Paths.get(uploadDir).toAbsolutePath().normalize();

            if (!Files.exists(uploadPath)) {
                Files.createDirectories(uploadPath);
            }

            for (MultipartFile file : files) {
                if (file != null && !file.isEmpty()) {
                    String originalFilename = file.getOriginalFilename();
                    String uniqueFilename = System.currentTimeMillis() + "_" + originalFilename;
                    Path filePath = uploadPath.resolve(uniqueFilename);
                    file.transferTo(filePath.toFile());
                    imagePaths.add("/" + uploadDir + uniqueFilename);
                }
            }

            if (!imagePaths.isEmpty()) {
                board.setImages(imagePaths);
            }
        }

        // 3. 카테고리 변경 시 매핑 테이블 업데이트
        String oldCategory = board.getCategory();
        String newCategory = req.getCategory();
        if (newCategory != null && !newCategory.trim().isEmpty() && !newCategory.equals(oldCategory)) {
            deleteCategoryMapping(board);
            board.setCategory(newCategory);
            saveCategoryMapping(board, newCategory);
        }

        boardRepository.save(board);
        return new BoardCreateResponsetDto(board);
    }

    private void deleteCategoryMapping(Board board) {
        String category = board.getCategory();
        if (category == null)
            return;

        List<Board> boards = List.of(board);
        switch (category) {
            case "top" -> topRepository.deleteByBoardIn(boards);
            case "bottom" -> bottomRepository.deleteByBoardIn(boards);
            case "outer" -> outerRepository.deleteByBoardIn(boards);
            case "jewelry" -> jewelryRepossitory.deleteByBoardIn(boards);
            case "one piece" -> onePieceRepository.deleteByBoardIn(boards);
            case "shoes" -> shoesRepository.deleteByBoardIn(boards);
            case "bag" -> bagRepository.deleteByBoardIn(boards);
        }
    }

    private void saveCategoryMapping(Board board, String category) {
        switch (category) {
            case "top" -> topRepository.save(new Top(board));
            case "bottom" -> bottomRepository.save(new Bottom(board));
            case "outer" -> outerRepository.save(new Outer_(board));
            case "jewelry" -> jewelryRepossitory.save(new Jewelry(board));
            case "one piece" -> onePieceRepository.save(new One_Piece(board));
            case "shoes" -> shoesRepository.save(new Shoes(board));
            case "bag" -> bagRepository.save(new Bag(board));
        }
    }
}
