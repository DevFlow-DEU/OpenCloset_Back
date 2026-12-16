package DevFlow.OpenCloset_Back.User.User_Service;

import DevFlow.OpenCloset_Back.Board.Repository.*;
import DevFlow.OpenCloset_Back.Board.entity.Board;
import DevFlow.OpenCloset_Back.Chat.ChatMessage.Repository.ChatMessageRepository;
import DevFlow.OpenCloset_Back.Chat.ChatRoom.Entity.ChatRoom;
import DevFlow.OpenCloset_Back.Chat.ChatRoom.Repository.ChatRoomRepository;
import DevFlow.OpenCloset_Back.Login.RefreshToken.RefreshTokenRepository;
import DevFlow.OpenCloset_Back.Wishlist.Repository.WishlistRepository;
import DevFlow.OpenCloset_Back.User.User_Repository.UserRepository;
import DevFlow.OpenCloset_Back.User.dto.req.UserCreateRequestDto;
import DevFlow.OpenCloset_Back.User.dto.res.MyPageProfileResponseDto;
import DevFlow.OpenCloset_Back.User.dto.res.MyProductResponseDto;
import DevFlow.OpenCloset_Back.User.dto.res.UserResponeDto;
import DevFlow.OpenCloset_Back.User.entity.User;
import DevFlow.OpenCloset_Back.Rental.Service.RentalService;
import org.springframework.transaction.annotation.Isolation;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.util.List;

import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.io.File;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final RentalService rentalService;
    private final BCryptPasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final BoardRepository boardRepository;
    private final TopRepository topRepository;
    private final BottomRepository bottomRepository;
    private final OuterRepository outerRepository;
    private final JewelryRepossitory jewelryRepossitory;
    private final One_pieceRepository onePieceRepository;
    private final ShoesRepository shoesRepository;
    private final BagRepository bagRepository;
    private final ChatRoomRepository chatRoomRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final WishlistRepository wishlistRepository;

    private static final String UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final String LOWER = "abcdefghijklmnopqrstuvwxyz";
    private static final String DIGITS = "0123456789";
    private static final String SPECIAL = "!@#$%^&*_";
    private static final String ALL_CHARS = UPPER + LOWER + DIGITS + SPECIAL;
    private static final SecureRandom RANDOM = new SecureRandom();

    public UserResponeDto registerUser(UserCreateRequestDto requestDto) {
        if (User.isReservedLoginKey(requestDto.getEmail())) {
            throw new IllegalArgumentException("사용할 수 없는 이메일입니다.");
        }
        // 이메일 중복 체크
        if (userRepository.findByEmail(requestDto.getEmail()).isPresent()) {
            throw new IllegalArgumentException("이미 사용 중인 이메일입니다.");
        }

        // 닉네임 중복 체크
        if (userRepository.findByNickname(requestDto.getNickname()).isPresent()) {
            throw new IllegalArgumentException("이미 사용 중인 닉네임입니다.");
        }

        // 비밀번호 암호화
        String encryptedPassword = passwordEncoder.encode(requestDto.getPassword());

        User user = new User();
        user.setEmail(requestDto.getEmail());
        user.setNickname(requestDto.getNickname());
        user.setPassword(encryptedPassword);
        user.setAddress(requestDto.getAddress());
        user.setProfileImage("/images/default_profile.png"); // 기본 프로필 이미지 설정

        userRepository.save(user);

        return new UserResponeDto(
                user.getEmail(),
                user.getAddress(),
                user.getNickname(),
                user.getProfileImage());
    }

    public MyPageProfileResponseDto getProfile(String email) {
        User user = findByEmail(email);
        return new MyPageProfileResponseDto(
                user.getNickname(),
                user.getAddress(),
                user.contactEmail(),
                user.getProfileImage());
    }

    @Transactional(readOnly = true)
    public List<MyProductResponseDto> getMyProducts(String email) {
        User user = findByEmail(email);
        List<Board> boards = boardRepository.findBySellerId(user.getId());

        return boards.stream().map(board -> new MyProductResponseDto(
                board.getId(),
                board.getTitle(),
                board.getPrice().intValue(),
                board.getStatus(),
                board.getFullImageUrls(),
                board.getCreatedAt() != null ? board.getCreatedAt().toString() : "")).toList();
    }

    @Transactional
    public void updateProfile(String email, MultipartFile file, String nickname, String address, String password) throws IOException {
        User user = findByEmail(email);

        // 1. 프로필 이미지 업데이트
        if (file != null && !file.isEmpty()) {
            String uploadDir = "uploads/profiles/";
            Path uploadPath = Paths.get(uploadDir).toAbsolutePath().normalize();

            if (!Files.exists(uploadPath)) {
                Files.createDirectories(uploadPath);
            }

            String originalFilename = file.getOriginalFilename();
            String uniqueFilename = System.currentTimeMillis() + "_" + originalFilename;
            Path filePath = uploadPath.resolve(uniqueFilename);

            file.transferTo(filePath.toFile());
            user.setProfileImage("/" + uploadDir + uniqueFilename);
        }

        // 2. 닉네임 업데이트
        if (nickname != null && !nickname.trim().isEmpty() && !nickname.equals(user.getNickname())) {
            if (userRepository.findByNickname(nickname).isPresent()) {
                throw new IllegalArgumentException("이미 사용 중인 닉네임입니다.");
            }
            user.setNickname(nickname);
        }

        // 3. 주소 업데이트
        if (address != null && !address.trim().isEmpty() && !address.equals(user.getAddress())) {
            user.setAddress(address);
        }

        // 4. 비밀번호 업데이트
        if (password != null && !password.trim().isEmpty()) {
            user.setPassword(passwordEncoder.encode(password));
        }

        userRepository.save(user);
    }

    public void resetPassword(String email) {
        User user = findByEmail(email);
        if (user.usesSeparateKakaoLogin()) {
            throw new IllegalArgumentException("사용자를 찾을 수 없습니다.");
        }

        String tempPassword = generateTempPassword();

        user.setPassword(passwordEncoder.encode(tempPassword));
        userRepository.save(user);

        emailService.sendTemporaryPassword(email, tempPassword);
    }

    public void changePassword(String email, String currentPassword, String newPassword) {
        User user = findByEmail(email);

        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new IllegalArgumentException("현재 비밀번호가 일치하지 않습니다.");
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteUser(String email, String password) {
        User user = findByEmail(email);

        if (!passwordEncoder.matches(password, user.getPassword())) {
            throw new IllegalArgumentException("비밀번호가 일치하지 않습니다.");
        }

        Long userId = user.getId();

        rentalService.prepareWithdrawal(userId);

        // 0. 찜 데이터 삭제
        wishlistRepository.deleteByUserId(userId);

        // 1. 채팅 메시지 삭제 (ChatRoom 참조하므로 먼저 삭제)
        List<ChatRoom> chatRooms = chatRoomRepository.findBySellerIdOrWearerId(userId, userId);
        if (!chatRooms.isEmpty()) {
            chatMessageRepository.deleteByChatRoomIn(chatRooms);
        }

        // 2. 채팅방 삭제
        chatRoomRepository.deleteBySellerIdOrWearerId(userId, userId);

        // 3. 카테고리 엔티티 삭제 (Board 참조하므로 Board보다 먼저 삭제)
        List<Board> userBoards = boardRepository.findBySellerId(userId);
        if (!userBoards.isEmpty()) {
            wishlistRepository.deleteByBoardIn(userBoards);
            topRepository.deleteByBoardIn(userBoards);
            bottomRepository.deleteByBoardIn(userBoards);
            outerRepository.deleteByBoardIn(userBoards);
            jewelryRepossitory.deleteByBoardIn(userBoards);
            onePieceRepository.deleteByBoardIn(userBoards);
            shoesRepository.deleteByBoardIn(userBoards);
            bagRepository.deleteByBoardIn(userBoards);
        }

        // 4. 게시물 삭제
        boardRepository.deleteBySellerId(userId);

        // 5. RefreshToken 삭제
        refreshTokenRepository.deleteByUsername(email);

        // 6. 유저 삭제
        userRepository.delete(user);
    }

    public boolean isNicknameDuplicate(String nickname) {
        return userRepository.findByNickname(nickname).isPresent();
    }

    public User findByEmail(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));
    }

    private String generateTempPassword() {
        StringBuilder sb = new StringBuilder(10);
        sb.append(UPPER.charAt(RANDOM.nextInt(UPPER.length())));
        sb.append(LOWER.charAt(RANDOM.nextInt(LOWER.length())));
        sb.append(DIGITS.charAt(RANDOM.nextInt(DIGITS.length())));
        sb.append(SPECIAL.charAt(RANDOM.nextInt(SPECIAL.length())));

        // 나머지 6자리는 전체 문자 풀에서 랜덤
        for (int i = 4; i < 10; i++) {
            sb.append(ALL_CHARS.charAt(RANDOM.nextInt(ALL_CHARS.length())));
        }

        char[] chars = sb.toString().toCharArray();
        for (int i = chars.length - 1; i > 0; i--) {
            int j = RANDOM.nextInt(i + 1);
            char temp = chars[i];
            chars[i] = chars[j];
            chars[j] = temp;
        }
        return new String(chars);
    }
}
