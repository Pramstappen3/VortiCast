package com.vorticast;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class VortiCastApplication {

    public static void main(String[] args) {
        SpringApplication.run(VortiCastApplication.class, args);
    }
}

