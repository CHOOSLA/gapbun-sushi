package com.gapbunsushi.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;

@SpringBootApplication
@EnableCaching
public class GapbunSushiApplication {

    public static void main(String[] args) {
        SpringApplication.run(GapbunSushiApplication.class, args);
    }
}
