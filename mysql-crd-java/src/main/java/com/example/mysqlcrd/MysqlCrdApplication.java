package com.example.mysqlcrd;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Spring Boot entrypoint for the MySQL CRD generator and Kubernetes controller.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class MysqlCrdApplication {

    /**
     * Starts the application context and triggers configured runners.
     *
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        SpringApplication.run(MysqlCrdApplication.class, args);
    }
}
