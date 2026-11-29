package dev.noby.packit;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class PackItApplication {

    public static void main(String[] args) {
        SpringApplication.run(PackItApplication.class, args);
    }
}
