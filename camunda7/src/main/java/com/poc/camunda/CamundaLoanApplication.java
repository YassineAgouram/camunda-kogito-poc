package com.poc.camunda;

import org.camunda.bpm.spring.boot.starter.annotation.EnableProcessApplication;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableProcessApplication("loan-approval-app")
public class CamundaLoanApplication {
    public static void main(String[] args) {
        SpringApplication.run(CamundaLoanApplication.class, args);
    }
}
