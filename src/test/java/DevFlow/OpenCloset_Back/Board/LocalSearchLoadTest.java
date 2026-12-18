package DevFlow.OpenCloset_Back.Board;

import DevFlow.OpenCloset_Back.Login.Jwt_Util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import java.io.File;
import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "OC_LOCAL_K6", matches = "true")
@ActiveProfiles("board-pagination-test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "server.address=127.0.0.1")
class LocalSearchLoadTest extends BoardPaginationTestDatabase {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    @Test
    void advancedSearch() throws Exception {
        BoardListTestData.seed(jdbc, 135);
        try {
            var runner = new ProcessBuilder("docker", "run", "--rm", "-i", "-e", "LOCAL_TOKEN",
                    "-e", "PORT", "grafana/k6:1.0.0", "run", "--quiet", "-");
            runner.environment().put("LOCAL_TOKEN", JwtUtil.generateToken(BoardListTestData.EMAIL, "ROLE_USER"));
            runner.environment().put("PORT", String.valueOf(port));
            runner.redirectInput(new File("src/test/resources/load/search.js"));
            runner.redirectErrorStream(true).redirectOutput(new File("build/search-k6.log"));
            assertThat(runner.start().waitFor()).isZero();
        } finally {
            BoardListTestData.clear(jdbc);
        }
    }
}
