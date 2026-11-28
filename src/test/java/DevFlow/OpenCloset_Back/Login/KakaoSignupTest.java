package DevFlow.OpenCloset_Back.Login;

import DevFlow.OpenCloset_Back.Login.Dto.req.KakaoSignupRequestDto;
import DevFlow.OpenCloset_Back.Login.Dto.req.LoginRequestDto;
import DevFlow.OpenCloset_Back.Login.Jwt_Util.JwtUtil;
import DevFlow.OpenCloset_Back.Login.Login_Service.LoginService;
import DevFlow.OpenCloset_Back.Login.Dto.res.KakaoUserInfoDto;
import DevFlow.OpenCloset_Back.Login.Kakao.service.KakaoService;
import DevFlow.OpenCloset_Back.Login.RefreshToken.RefreshTokenService;
import DevFlow.OpenCloset_Back.User.User_Repository.UserRepository;
import DevFlow.OpenCloset_Back.User.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class KakaoSignupTest {
    private final UserRepository repository = mock(UserRepository.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private final RefreshTokenService refreshTokens = mock(RefreshTokenService.class);
    private final KakaoService service = new KakaoService(repository, refreshTokens, encoder);
    private User user;
    private KakaoSignupRequestDto request;

    @BeforeEach
    void setup() {
        user = new User();
        user.setId(1L);
        user.setEmail("user@example.com");
        user.setKakaoId("123");
        user.setPassword("old-hash");
        when(repository.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        request = new KakaoSignupRequestDto();
        request.setNickname(" 옷친구 ");
        request.setAddress(" 서울시 강남구 ");
        request.setPassword("password123!");
        request.setPasswordConfirm("password123!");
    }

    @Test
    void savesProfileAndHashesPassword() {
        var response = service.completeSignup(user.getEmail(), request);
        assertEquals("옷친구", response.getNickname());
        assertEquals("서울시 강남구", response.getAddress());
        assertTrue(encoder.matches(request.getPassword(), user.getPassword()));
        assertTrue(user.getKakaoSignupCompleted());
        verify(repository).save(user);
    }

    @Test
    void rejectsPasswordMismatchWithoutSaving() {
        request.setPasswordConfirm("different");
        assertThrows(IllegalArgumentException.class, () -> service.completeSignup(user.getEmail(), request));
        assertEquals("old-hash", user.getPassword());
        verify(repository, never()).save(any());
    }

    @Test
    void rejectsOtherUsersNickname() {
        User other = new User();
        other.setId(2L);
        when(repository.findByNickname("옷친구")).thenReturn(Optional.of(other));
        assertThrows(IllegalArgumentException.class, () -> service.completeSignup(user.getEmail(), request));
        verify(repository, never()).save(any());
    }

    @Test
    void allowsOwnNickname() {
        when(repository.findByNickname("옷친구")).thenReturn(Optional.of(user));
        assertDoesNotThrow(() -> service.completeSignup(user.getEmail(), request));
    }

    @Test
    void rejectsCompletedSignupAndNonKakaoAccount() {
        user.setKakaoSignupCompleted(true);
        assertThrows(IllegalArgumentException.class, () -> service.completeSignup(user.getEmail(), request));
        user.setKakaoSignupCompleted(false);
        user.setKakaoId(null);
        assertThrows(IllegalArgumentException.class, () -> service.completeSignup(user.getEmail(), request));
        verify(repository, never()).save(any());
    }

    @Test
    void rejectsMissingFieldsAndOversizePassword() {
        request.setAddress(" ");
        assertThrows(IllegalArgumentException.class, () -> service.completeSignup(user.getEmail(), request));
        request.setAddress("서울");
        request.setPassword("가".repeat(25));
        request.setPasswordConfirm(request.getPassword());
        assertThrows(IllegalArgumentException.class, () -> service.completeSignup(user.getEmail(), request));
        verify(repository, never()).save(any());
    }

    @Test
    void callbackReportsWhetherSignupIsRequired() {
        var info = new KakaoUserInfoDto();
        info.setId(123L);
        when(repository.findByKakaoId("123")).thenReturn(Optional.of(user));
        assertTrue(service.loginOrRegister(info).isSignupRequired());
        user.setKakaoSignupCompleted(true);
        assertFalse(service.loginOrRegister(info).isSignupRequired());
    }

    @Test
    void sameEmailCreatesDistinctAccountsAndTokenSubjects() {
        user.setKakaoId(null);
        user.setPassword(encoder.encode(request.getPassword()));
        var info = new KakaoUserInfoDto();
        info.setId(456L);
        var account = new KakaoUserInfoDto.KakaoAccount();
        account.setEmail(user.getEmail());
        info.setKakao_account(account);

        var firstLogin = service.loginOrRegister(info);
        var savedUser = ArgumentCaptor.forClass(User.class);
        verify(repository).save(savedUser.capture());
        User kakaoUser = savedUser.getValue();

        assertNotSame(user, kakaoUser);
        assertNull(user.getKakaoId());
        assertEquals("456", kakaoUser.getKakaoId());
        assertEquals(user.getEmail(), kakaoUser.getKakaoEmail());
        assertEquals(user.getEmail(), firstLogin.getEmail());
        assertTrue(firstLogin.isSignupRequired());
        assertEquals(kakaoUser.getEmail(), JwtUtil.extractUsername(firstLogin.getAccessToken()));
        verify(refreshTokens).saveRefreshToken(kakaoUser.getEmail(), firstLogin.getRefreshToken());

        when(repository.findByKakaoId("456")).thenReturn(Optional.of(kakaoUser));
        var nextLogin = service.loginOrRegister(info);
        assertEquals(kakaoUser.getEmail(), JwtUtil.extractUsername(nextLogin.getAccessToken()));
        verify(repository, times(1)).save(any(User.class));

        var emailService = new LoginService(repository, refreshTokens, encoder);
        var credentials = new LoginRequestDto();
        credentials.setEmail(user.getEmail());
        credentials.setPassword(request.getPassword());
        var emailLogin = emailService.loginUser(credentials);
        assertEquals(user.getEmail(), JwtUtil.extractUsername(emailLogin.getAccessToken()));

        kakaoUser.setPassword(user.getPassword());
        when(repository.findByEmail(kakaoUser.getEmail())).thenReturn(Optional.of(kakaoUser));
        credentials.setEmail(kakaoUser.getEmail());
        assertThrows(ResponseStatusException.class, () -> emailService.loginUser(credentials));
    }
}
