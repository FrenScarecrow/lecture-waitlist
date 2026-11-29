package com.lecturewaitlist;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.lecturewaitlist.mapper")
public class LectureWaitlistApplication {

    public static void main(String[] args) {
        SpringApplication.run(LectureWaitlistApplication.class, args);
    }
}
