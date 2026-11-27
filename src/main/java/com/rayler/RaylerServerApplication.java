package com.rayler;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class RaylerServerApplication {
    public static void main(String[] args) {
        SpringApplication.run(RaylerServerApplication.class, args);
    }
}
