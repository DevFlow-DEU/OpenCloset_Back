package DevFlow.OpenCloset_Back.Login.Login_Controller;

import DevFlow.OpenCloset_Back.Login.Dto.req.LoginRequestDto;
import DevFlow.OpenCloset_Back.Login.Dto.res.LoginResponseDto;
import DevFlow.OpenCloset_Back.Login.Login_Service.LoginService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class LoginController {
    private final LoginService loginService;

    @Operation(summary = "일반 이메일 로그인",
            description = "일반 회원가입에서 입력한 이메일과 비밀번호를 JSON으로 보냅니다. 같은 이메일로 별도 카카오 계정이 있어도 일반 회원으로 로그인합니다.",
            security = {})
    @ApiResponse(responseCode = "200", description = "로그인 성공")
    @ApiResponse(responseCode = "401", description = "이메일 또는 비밀번호 불일치")
    @PostMapping("/login")
    public ResponseEntity<LoginResponseDto> loginUser(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = LoginRequestDto.class),
                            examples = @ExampleObject(value = """
                                    {"email":"member@example.com","password":"ExamplePass123!"}
                                    """)))
            @RequestBody LoginRequestDto requestDto) {
        LoginResponseDto responseDto = loginService.loginUser(requestDto);
        return ResponseEntity.ok(responseDto);
    }
}
