package DevFlow.OpenCloset_Back.Board.Controller;

import DevFlow.OpenCloset_Back.Board.Service.BoardService;
import DevFlow.OpenCloset_Back.Board.dto.req.*;
import DevFlow.OpenCloset_Back.Board.dto.res.*;
import DevFlow.OpenCloset_Back.Security.CustomUserDetailsService;
import DevFlow.OpenCloset_Back.User.User_Repository.UserRepository;
import DevFlow.OpenCloset_Back.User.User_Service.UserService;
import DevFlow.OpenCloset_Back.User.entity.User;
import DevFlow.OpenCloset_Back.Wishlist.Service.WishlistService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.util.List;
import java.util.Set;

@Tag(name = "Board API", description = "게시물 관련 API")
@RestController
@RequiredArgsConstructor
@RequestMapping("/board")
public class BoardController {
    private final BoardService boardService;
    private final UserRepository userRepository;
    private final UserService userService;
    private final WishlistService wishlistService;
    private static final Logger logger = LoggerFactory.getLogger(BoardController.class);
    private final CustomUserDetailsService customUserDetailsService;

    /**
     * DTO 리스트에 로그인 유저의 찜 여부 및 본인 상품 여부를 일괄 매핑하는 헬퍼 메서드
     */
    private void applyWishedStatus(List<BoardCreateResponsetDto> dtos, UserDetails userDetails) {
        if (dtos.isEmpty())
            return;

        if (userDetails == null) {
            dtos.forEach(dto -> {
                dto.setIsWished(false);
                dto.setIsOwner(false);
            });
            return;
        }

        User user = userService.findByEmail(userDetails.getUsername());
        Set<Long> wishedIds = wishlistService.getWishedBoardIds(user.getId());
        dtos.forEach(dto -> {
            dto.setIsWished(wishedIds.contains(dto.getId()));
            dto.setIsOwner(user.getId().equals(dto.getSellerId()));
        });
    }

    @Operation(summary = "상품 목록 커서 조회", description = "로그인 사용자의 프로필 주소와 같은 판매자의 상품을 대여완료 상품을 제외하고 수정일 내림차순·ID 내림차순으로 조회합니다. "
            + "size는 기본 20, 최대 100이며 첫 요청에서는 cursor를 생략합니다. 다음 요청에 nextCursor를 그대로 전달하고 hasNext가 false이면 중단합니다. "
            + "응답은 기존 배열에서 items, nextCursor, hasNext 객체로 변경되었습니다. 전체 개수는 집계하지 않습니다. "
            + "조회 중 상품이 수정되면 정렬 위치가 바뀌어 누락·중복될 수 있으므로 새로고침 시 cursor를 초기화합니다. (토큰 인증 필수)")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "상품 목록 조회 성공",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = BoardCursorResponseDto.class))),
            @ApiResponse(responseCode = "400", description = "잘못된 커서 또는 조회 개수",
                    content = @Content(mediaType = "application/json", examples = @ExampleObject(
                            value = "{\"status\":400,\"error\":\"Bad Request\",\"message\":\"상품 조회 개수는 1~100개여야 합니다.\",\"timestamp\":\"2026-11-11T10:00:00\"}"))),
            @ApiResponse(responseCode = "401", description = "토큰 누락·오류·만료")
    })
    @GetMapping("/All")
    public BoardCursorResponseDto getPosts(
            @Parameter(description = "직전 응답의 nextCursor. 첫 요청은 생략") @RequestParam(required = false) String cursor,
            @Parameter(description = "조회 개수 (1~100, 기본 20)", example = "20",
                    schema = @Schema(type = "integer", format = "int32", defaultValue = "20", minimum = "1", maximum = "100"))
            @RequestParam(defaultValue = "20") int size,
            @Parameter(hidden = true) @AuthenticationPrincipal UserDetails userDetails) {
        User loginUser = userService.findByEmail(userDetails.getUsername());
        return boardService.getPosts(loginUser, cursor, size);
    }

    @Operation(summary = "새 게시물 생성", description = "새로운 옷 대여 게시물을 작성합니다. 작성자는 로그인 사용자(seller)로 지정됩니다. "
            + "판매자의 프로필에 내 동네가 등록되어 있어야 하며, 미등록 시 이미지·게시글 저장 전에 400을 반환합니다. "
            + "상품 폼의 detailAddress, latitude, longitude는 상품별 거래 장소이며 프로필 주소를 대체하지 않습니다. (토큰 인증 필수)")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "게시물 생성 성공",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = BoardCreateResponsetDto.class))),
            @ApiResponse(responseCode = "400", description = "내 동네 미등록, 미지원 카테고리, 음수 가격 또는 종료일이 시작일보다 빠른 경우",
                    content = @Content(mediaType = "application/json", examples = @ExampleObject(name = "내 동네 미설정",
                            value = "{\"status\":400,\"error\":\"Bad Request\",\"message\":\"상품을 등록하려면 먼저 내 동네를 설정해 주세요.\",\"timestamp\":\"2026-11-11T10:00:00\"}")))
    })
    @PostMapping(value = "/create", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public BoardCreateResponsetDto createBoard(@ModelAttribute BoardCreateRequestDto requestDto,
            @AuthenticationPrincipal UserDetails userDetails) throws IOException {

        String email = userDetails.getUsername();
        logger.info("인증된 유저 이메일: {}", email);

        User seller = userService.findByEmail(email);
        logger.info("조회된 판매자(seller) ID: {}", seller.getId());

        BoardCreateResponsetDto dto = boardService.createBoard(requestDto, seller);
        dto.setIsOwner(true); // 생성한 본인이기 때문에 무조건 true
        return dto;
    }

    @Operation(summary = "게시물 수정 (로직 구현됨 ✅)", description = "본인이 작성한 게시물을 수정합니다. 카테고리가 바뀌면 서브 테이블 매핑도 자동으로 이전됩니다. 이미지를 보내면 새 이미지로 덮어써집니다. (토큰 인증 필수)")
    @ApiResponse(responseCode = "200", description = "게시물 수정 성공")
    @ApiResponse(responseCode = "400", description = "소유자 불일치, 미지원 카테고리, 음수 가격 또는 종료일이 시작일보다 빠른 경우")
    @PutMapping(value = "/{id}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public BoardCreateResponsetDto updateBoard(
            @io.swagger.v3.oas.annotations.Parameter(description = "수정할 게시물 ID", example = "1") @PathVariable Long id,
            @ModelAttribute BoardUpdateRequestDto requestDto,
            @AuthenticationPrincipal UserDetails userDetails) throws IOException {

        String email = userDetails.getUsername();
        User user = userService.findByEmail(email);

        BoardCreateResponsetDto dto = boardService.updateBoard(id, requestDto, user);
        dto.setIsOwner(true); // 수정한 본인이기 때문에 무조건 true
        dto.setIsWished(wishlistService.isWished(user.getId(), id)); // 본인의 기존 찜 여부 매핑
        return dto;
    }

    @Operation(summary = "특정 게시물 상세 조회", description = "게시물 ID로 상세 정보를 조회합니다. seller/buyer 정보, 상태, 좌표, 대여기간, 이미지 목록, 찜 여부, 본인 게시물 여부가 포함됩니다. 제공자 탈퇴로 삭제된 완료 상품은 해당 대여자에게만 보관 내역(archived=true)을 반환합니다.")
    @ApiResponse(responseCode = "200", description = "게시물 조회 성공")
    @GetMapping("/{id}")
    public BoardCreateResponsetDto getPost(
            @io.swagger.v3.oas.annotations.Parameter(description = "게시물 ID", example = "1") @PathVariable Long id,
            @AuthenticationPrincipal UserDetails userDetails) {
        User user = userDetails == null ? null : userService.findByEmail(userDetails.getUsername());
        BoardCreateResponsetDto dto = boardService.getPost(id, user);
        if (user != null) {
            dto.setIsWished(wishlistService.isWished(user.getId(), id));
            dto.setIsOwner(user.getId().equals(dto.getSellerId()));
        } else {
            dto.setIsWished(false);
            dto.setIsOwner(false);
        }
        return dto;
    }

    @Operation(summary = "상의(top) 카테고리 목록 조회")
    @GetMapping("/top")
    public List<TopsResponseDto> getTops() {
        return boardService.getTops();
    }

    @Operation(summary = "하의(bottom) 카테고리 목록 조회")
    @GetMapping("/bottom")
    public List<BottomsReponseDto> getBottoms() {
        return boardService.getBottoms();
    }

    @Operation(summary = "아우터(outer) 카테고리 목록 조회")
    @GetMapping("/outher")
    public List<OutherResponseDto> getOuter() {
        return boardService.getOuters();
    }

    @Operation(summary = "원피스(onepiece) 카테고리 목록 조회")
    @GetMapping("/onepiece")
    public List<One_pieceResponseDto> getOnePieces() {
        return boardService.getOnePieces();
    }

    @Operation(summary = "주얼리(jewelry) 카테고리 목록 조회")
    @GetMapping("/jewelry")
    public List<JewelryResponseDto> getJewelry() {
        return boardService.getJewelry();
    }

    @Operation(summary = "신발(shoes) 카테고리 목록 조회")
    @GetMapping("/shoes")
    public List<ShoesResponseDto> getShoes() {
        return boardService.getShoes();
    }

    @Operation(summary = "가방(bag) 카테고리 목록 조회")
    @GetMapping("/bag")
    public List<BagsResponseDto> getBags() {
        return boardService.getBags();
    }

    // ============================================
    // 상태관리 API
    // ============================================

    @Operation(summary = "게시물 대여 상태 변경 및 예약 취소", description = "게시물의 대여 상태를 변경합니다. "
            + "본인이 올린 게시물(seller)만 변경 가능합니다. "
            + "'예약중'으로 변경 시 해당 상품의 채팅 참여자 ID인 buyerId를 함께 보내야 합니다. "
            + "상태 흐름: 대여가능 → 예약중 → 대여중 → 대여완료. "
            + "예약중인 상품을 대여가능으로 변경하면 예약이 취소되고 대여자 지정이 해제됩니다. "
            + "예약 취소에는 buyerId가 필요하지 않습니다. (토큰 인증 필수)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "상태 변경 성공. 예약 취소 시 status는 대여가능, buyerId는 null입니다.",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = BoardCreateResponsetDto.class))),
            @ApiResponse(responseCode = "400", description = "존재하지 않는 게시물, 소유자가 아닌 요청, 허용되지 않는 상태 변경 또는 대여자 오류",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, examples = @ExampleObject(
                            name = "대여 중 예약 취소 시도",
                            value = """
                                    {"status":400,"error":"Bad Request","message":"상태 전환이 불가능합니다. 현재: 대여중 → 요청: 대여가능","timestamp":"2026-12-15T12:00:00"}
                                    """))),
            @ApiResponse(responseCode = "401", description = "토큰 누락·오류·만료",
                    content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE, schema = @Schema(type = "string")))
    })
    @PatchMapping("/{id}/status")
    public BoardCreateResponsetDto updateStatus(
            @io.swagger.v3.oas.annotations.Parameter(description = "게시물 ID", example = "1") @PathVariable Long id,
            @Parameter(description = "변경할 상태", schema = @Schema(allowableValues = {"대여가능", "예약중", "대여중", "대여완료"}),
                    examples = {@ExampleObject(name = "예약 취소", value = "대여가능"),
                            @ExampleObject(name = "예약", value = "예약중"),
                            @ExampleObject(name = "대여 시작", value = "대여중"),
                            @ExampleObject(name = "반납 완료", value = "대여완료")}) @RequestParam String status,
            @Parameter(description = "해당 상품의 채팅 참여자 ID. 예약중으로 변경할 때만 필수입니다.") @RequestParam(required = false) Long buyerId,
            @Parameter(hidden = true) @AuthenticationPrincipal UserDetails userDetails) {
        String email = userDetails.getUsername();
        User user = userService.findByEmail(email);
        return boardService.updateStatus(id, status, user, buyerId);
    }

    @Operation(summary = "내 상품 상태별 필터링 조회", description = "로그인한 유저(seller)가 등록한 상품을 상태별로 필터링하여 조회합니다. "
            + "status 파라미터를 안 보내면 전체 조회. 응답에 총 상품 수(totalCount)가 포함됩니다. (토큰 인증 필수)")
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @GetMapping("/my")
    public BoardListResponseDto getMyBoardsByStatus(
            @io.swagger.v3.oas.annotations.Parameter(description = "필터링할 상태값 (대여가능 / 예약중 / 대여중 / 대여완료). 비워두면 전체 조회", example = "대여중") @RequestParam(required = false) String status,
            @AuthenticationPrincipal UserDetails userDetails) {
        String email = userDetails.getUsername();
        User user = userService.findByEmail(email);
        List<BoardCreateResponsetDto> boards = boardService.getMyBoards(user, status);
        applyWishedStatus(boards, userDetails);
        return new BoardListResponseDto(boards, boards.size());
    }

    // ============================================
    // Owner / Renter 필터 API
    // ============================================

    @Operation(summary = "Owner(빌려준) 상품 목록 조회 (로직 구현됨 ✅)", description = "로그인한 유저가 '빌려준' 상품(예약·대여 중이거나 반납이 완료된 게시물) 목록을 조회합니다. "
            + "status 파라미터로 상태 필터링 가능. 응답에 총 상품 수(totalCount)가 포함됩니다. (토큰 인증 필수)")
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @GetMapping("/my/owner")
    public BoardListResponseDto getOwnerBoards(
            @io.swagger.v3.oas.annotations.Parameter(description = "상태 필터 (대여가능 / 예약중 / 대여중 / 대여완료). 비워두면 전체", example = "대여중") @RequestParam(required = false) String status,
            @AuthenticationPrincipal UserDetails userDetails) {
        String email = userDetails.getUsername();
        User user = userService.findByEmail(email);
        List<BoardCreateResponsetDto> boards = boardService.getOwnerBoards(user, status);
        applyWishedStatus(boards, userDetails);
        return new BoardListResponseDto(boards, boards.size());
    }

    @Operation(summary = "Renter(빌린) 상품 목록 조회 (로직 구현됨 ✅)", description = "로그인한 유저가 '빌린' 상품(제공자 탈퇴 후 보존된 완료 내역 포함, archived=true이면 상세 게시물 없음) 목록을 조회합니다. "
            + "status 파라미터로 상태 필터링 가능. 응답에 총 상품 수(totalCount)가 포함됩니다. (토큰 인증 필수)")
    @ApiResponse(responseCode = "200", description = "조회 성공")
    @GetMapping("/my/renter")
    public BoardListResponseDto getRenterBoards(
            @io.swagger.v3.oas.annotations.Parameter(description = "상태 필터 (대여가능 / 예약중 / 대여중 / 대여완료). 비워두면 전체", example = "대여중") @RequestParam(required = false) String status,
            @AuthenticationPrincipal UserDetails userDetails) {
        String email = userDetails.getUsername();
        User user = userService.findByEmail(email);
        List<BoardCreateResponsetDto> boards = boardService.getRenterBoards(user, status);
        applyWishedStatus(boards, userDetails);
        return new BoardListResponseDto(boards, boards.size());
    }
}
