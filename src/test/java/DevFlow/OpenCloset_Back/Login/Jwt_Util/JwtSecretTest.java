package DevFlow.OpenCloset_Back.Login.Jwt_Util;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtSecretTest {
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"too-short", "                                   "})
    void rejectsMissingOrWeakConfiguration(String value) {
        assertThatThrownBy(() -> JwtUtil.signingKey(value)).isInstanceOf(IllegalStateException.class);
    }
}
