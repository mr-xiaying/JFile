package com.jfile;

import com.jfile.config.JFileProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(JFileProperties.class)
public class JFileApplication {
    public static void main(String[] args) {
        SpringApplication.run(JFileApplication.class, args);
    }
}
