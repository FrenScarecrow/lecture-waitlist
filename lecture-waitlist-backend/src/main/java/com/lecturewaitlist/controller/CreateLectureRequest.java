package com.lecturewaitlist.controller;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/**
 * 发布讲座请求体（Bean Validation 负责必填与容量下限，规则 8：422 VALIDATION_ERROR）。
 * 报名开始时间（regOpenAt）可选；为空表示发布即开放报名（由 service 默认当前时间）。
 * 结束时间晚于开始时间、报名窗口区间由 {@code LectureService} 校验。
 */
public record CreateLectureRequest(
        @NotBlank(message = "标题不能为空")
        @Size(max = 200, message = "标题过长")
        String title,

        @NotNull(message = "开始时间不能为空")
        Instant startAt,

        @NotNull(message = "结束时间不能为空")
        Instant endAt,

        @NotNull(message = "容量不能为空")
        @Min(value = 1, message = "容量必须大于 0")
        Integer capacity,

        Instant regOpenAt,

        @Size(max = 200, message = "地点过长")
        String location,

        @Size(max = 100, message = "主讲人过长")
        String speaker,

        @Size(max = 50, message = "类型过长")
        String type) {
}
