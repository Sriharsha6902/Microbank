package microbank.config_service;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.config.server.EnableConfigServer;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigServiceApplicationTests {

    @Test
    void configServerAnnotationPresent() {
        assertTrue(ConfigServiceApplication.class.isAnnotationPresent(EnableConfigServer.class));
    }

}
