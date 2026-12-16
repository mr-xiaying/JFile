package com.jfile;

import com.jfile.controller.AdminController;
import com.jfile.controller.AuthController;
import com.jfile.controller.ClipboardController;
import com.jfile.controller.FileController;
import com.jfile.controller.SystemController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 上下文冒烟测试：全部 Bean 能装配、SQLite 能建表、调度能注册，
 * 数据目录指向临时目录，不污染真实用户目录。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "jfile.auth-enabled=false",
                "server.port=0"
        })
class JFileApplicationTest {

    private static final Path DATA_DIR = createTempDir();

    private static Path createTempDir() {
        try {
            return Files.createTempDirectory("jfile-test-");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("jfile.data-dir", DATA_DIR::toString);
    }

    @Autowired
    private FileController fileController;
    @Autowired
    private ClipboardController clipboardController;
    @Autowired
    private AuthController authController;
    @Autowired
    private SystemController systemController;
    @Autowired
    private AdminController adminController;

    @Test
    void contextLoadsWithAllControllers() {
        assertNotNull(fileController);
        assertNotNull(clipboardController);
        assertNotNull(authController);
        assertNotNull(systemController);
        assertNotNull(adminController);
    }
}
