package DevFlow.OpenCloset_Back.User.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.Locale;

@Getter
@Setter
@Entity
@Table(name = "users")
@NoArgsConstructor
@AllArgsConstructor
public class User {
    public static final String KAKAO_LOGIN_KEY_PREFIX = "kakao:";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String email; // 일반 회원 이메일 또는 카카오 회원의 내부 로그인 키

    @Column(nullable = false)
    private String password; // 비밀번호

    @Column(nullable = false)
    private String nickname; // 이름

    @Column(nullable = true)
    private String address; // 주소



    @Column(nullable = true)
    private String profileImage; // 프로필 이미지 경로 (URL)

    @Column(unique = true)
    private String kakaoId;

    private String kakaoEmail;

    private Boolean kakaoSignupCompleted;

    public static boolean isReservedLoginKey(String value) {
        return value != null && value.strip().toLowerCase(Locale.ROOT).startsWith(KAKAO_LOGIN_KEY_PREFIX);
    }

    public boolean usesSeparateKakaoLogin() {
        return kakaoId != null && isReservedLoginKey(email);
    }

    public String contactEmail() {
        if (!usesSeparateKakaoLogin()) {
            return email;
        }
        return kakaoEmail == null || kakaoEmail.isBlank() ? "kakao_" + kakaoId + "@kakao.com" : kakaoEmail;
    }

    public String getProfileImage() {
        if (this.profileImage != null && !this.profileImage.startsWith("http")) {
            return "https://opencloset.jihongeek.com" + this.profileImage;
        }
        return this.profileImage;
    }
}
