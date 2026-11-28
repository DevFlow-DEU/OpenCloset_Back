package DevFlow.OpenCloset_Back.Login.Kakao.controller;

import DevFlow.OpenCloset_Back.Login.Dto.res.KakaoUserInfoDto;
import DevFlow.OpenCloset_Back.Login.Dto.res.LoginResponseDto;
import DevFlow.OpenCloset_Back.Login.Kakao.service.KakaoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import DevFlow.OpenCloset_Back.Login.Dto.req.KakaoSignupRequestDto;
import DevFlow.OpenCloset_Back.User.dto.res.UserResponeDto;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("/auth/kakao")
@RequiredArgsConstructor
@Tag(name = "카카오 로그인",
        description = "카카오 고유 ID로 로그인합니다. 일반 회원과 같은 이메일을 사용해도 별도 회원 계정으로 관리합니다.")
public class KakaoLoginController {

    private final KakaoService kakaoService;

    @Value("${kakao.client-id}")
    private String clientId;

    @Value("${kakao.redirect-uri}")
    private String redirectUri;

    @Operation(summary = "카카오 로그인 URL 조회",
            description = """
                    Try it out으로 요청한 뒤 응답의 URL을 브라우저에서 열어 카카오 계정을 인증합니다.
                    인증을 마치면 서버에 설정된 redirect_uri로 이동하며 URL의 쿼리로 인가 코드(code)가 전달됩니다.
                    리다이렉트 페이지가 콜백 API를 자동으로 호출하는 환경에서는 그 요청으로 테스트 결과를 확인하세요.
                    Swagger에서 콜백을 직접 호출하려면 자동 호출에 사용되지 않은 새 인가 코드가 필요합니다.
                    """,
            security = {})
    @ApiResponse(responseCode = "200", description = "브라우저에서 열 카카오 인증 URL",
            content = @Content(mediaType = "text/plain", schema = @Schema(type = "string", format = "uri")))
    @GetMapping("/login-url")
    public ResponseEntity<String> getKakaoLoginUrl() {
        String kakaoLoginUrl = "https://kauth.kakao.com/oauth/authorize"
                + "?client_id=" + clientId
                + "&redirect_uri=" + redirectUri
                + "&response_type=code";
        return ResponseEntity.ok(kakaoLoginUrl);
    }

    @Operation(summary = "카카오 로그인 콜백",
            description = """
                    카카오 인가 코드로 인증하고 오픈클로젯의 accessToken과 refreshToken을 반환합니다.
                    카카오 고유 ID로 회원을 조회합니다. 처음 등록되는 카카오 ID는 일반 회원과 이메일이 같아도
                    별도의 회원으로 생성됩니다. 이후 같은 카카오 ID로 로그인하면 그 카카오 회원을 재사용합니다.
                    일반 계정과 카카오 계정의 게시글·채팅은 각각의 회원에 귀속됩니다.

                    #### 같은 이메일로 테스트
                    1. 카카오가 제공하는 이메일로 POST /auth/register에서 일반 회원을 만들고 POST /auth/login으로 로그인합니다.
                    2. GET /auth/kakao/login-url에서 받은 URL로 카카오 인증을 진행합니다.
                    3. Swagger에서 직접 호출할 때는 Try it out의 code에 아직 사용되지 않은 인가 코드를 입력합니다.
                    4. 처음 등록하는 카카오 ID라면 200과 signupRequired: true가 반환됩니다. 추가 정보 등록 후 새 인가 코드로
                       한 번 더 로그인하면 같은 카카오 회원으로 로그인되며 signupRequired: false가 반환됩니다.
                    5. 일반 계정은 기존 이메일과 비밀번호로 POST /auth/login에서 계속 로그인할 수 있습니다.
                    """,
            security = {})
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "카카오 로그인 성공",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = LoginResponseDto.class),
                            examples = {
                                    @ExampleObject(name = "추가 정보 등록 필요", value = """
                                            {"email":"member@example.com","nickname":"카카오회원","message":"카카오 로그인 성공",
                                             "accessToken":"<accessToken>","refreshToken":"<refreshToken>",
                                             "profileImage":"https://opencloset.jihongeek.com/images/default_profile.png","signupRequired":true}
                                            """),
                                    @ExampleObject(name = "추가 정보 등록 완료", value = """
                                            {"email":"member@example.com","nickname":"옷친구","message":"카카오 로그인 성공",
                                             "accessToken":"<accessToken>","refreshToken":"<refreshToken>",
                                             "profileImage":"https://opencloset.jihongeek.com/images/default_profile.png","signupRequired":false}
                                            """)
                            })),
            @ApiResponse(responseCode = "400", description = "인가 코드 또는 카카오 사용자 ID 누락"),
            @ApiResponse(responseCode = "500", description = "카카오 로그인 처리 중 오류 발생")
    })
    @GetMapping("/callback")
    public ResponseEntity<LoginResponseDto> kakaoCallback(
            @Parameter(description = "카카오 인증 후 전달된 일회용 인가 코드. 재로그인 테스트에는 새 코드를 발급받으세요.", required = true) @RequestParam("code") String code) {

        log.info("카카오 로그인 콜백 - 인가 코드 수신");

        String accessToken = kakaoService.getAccessToken(code);
        KakaoUserInfoDto userInfo = kakaoService.getUserInfo(accessToken);
        LoginResponseDto responseDto = kakaoService.loginOrRegister(userInfo);

        return ResponseEntity.ok(responseDto);
    }

    @Operation(summary = "카카오 회원가입 추가 정보 등록", description = "콜백에서 signupRequired가 true인 카카오 회원의 닉네임·주소·비밀번호를 한 번 등록합니다. "
            + "Swagger Authorize에 콜백에서 받은 accessToken을 입력하세요. 완료 후 기존 accessToken과 refreshToken을 계속 사용하며 다음 카카오 로그인부터 signupRequired는 false입니다. "
            + "닉네임 확인은 GET /auth/check_nickname을 사용합니다. 최종 저장에서도 중복을 검사하며 본인 닉네임은 허용합니다. "
            + "현재 위치의 주소 변환은 프론트에서 처리한 뒤 주소 문자열을 보내야 합니다.")
    @SecurityRequirement(name = "JWT")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "추가 정보 등록 완료",
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = UserResponeDto.class),
                            examples = @ExampleObject(value = "{\"email\":\"user@example.com\",\"nickname\":\"옷친구\",\"address\":\"서울특별시 강남구 역삼동\",\"profileImage\":\"https://opencloset.jihongeek.com/images/default_profile.png\"}"))),
            @ApiResponse(responseCode = "400", description = "필수값 누락, 길이 제한 위반, 닉네임 중복, 비밀번호 확인 불일치, 일반 회원 요청 또는 이미 등록 완료",
                    content = @Content(mediaType = "application/json", examples = {
                            @ExampleObject(name = "닉네임 중복", value = "{\"status\":400,\"error\":\"Bad Request\",\"message\":\"이미 사용 중인 닉네임입니다.\",\"timestamp\":\"2026-11-13T12:00:00\"}"),
                            @ExampleObject(name = "비밀번호 확인 불일치", value = "{\"status\":400,\"error\":\"Bad Request\",\"message\":\"비밀번호 확인이 일치하지 않습니다.\",\"timestamp\":\"2026-11-13T12:00:00\"}")
                    })),
            @ApiResponse(responseCode = "401", description = "JWT 누락 또는 만료·유효하지 않은 토큰",
                    content = @Content(schema = @Schema(type = "string"), examples = @ExampleObject(value = "Unauthorized: Full authentication is required to access this resource")))
    })
    @PostMapping("/register")
    public ResponseEntity<UserResponeDto> completeSignup(
            @Parameter(hidden = true) @AuthenticationPrincipal UserDetails userDetails,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = KakaoSignupRequestDto.class),
                            examples = @ExampleObject(value = """
                                    {"nickname":"옷친구","address":"서울특별시 강남구 역삼동",
                                     "password":"ExamplePass123!","passwordConfirm":"ExamplePass123!"}
                                    """)))
            @RequestBody KakaoSignupRequestDto request) {
        return ResponseEntity.ok(kakaoService.completeSignup(userDetails.getUsername(), request));
    }

}
