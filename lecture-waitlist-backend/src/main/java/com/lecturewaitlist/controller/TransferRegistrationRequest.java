package com.lecturewaitlist.controller;

import jakarta.validation.constraints.NotBlank;

/**
 * 名额转让请求：受让同学以学号（{@code user.username}）标识。
 */
public record TransferRegistrationRequest(
        @NotBlank(message = "请输入受让同学学号") String targetUsername) {
}
