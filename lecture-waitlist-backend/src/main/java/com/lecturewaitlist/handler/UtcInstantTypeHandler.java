package com.lecturewaitlist.handler;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.MappedTypes;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Calendar;
import java.util.TimeZone;

/**
 * 规则 7：时间一律存 UTC。
 * MySQL {@code DATETIME} 列无时区语义，MyBatis 内置 {@code InstantTypeHandler} 依赖 JVM 默认时区，
 * 会写入本地墙钟时间（本机为 Asia/Shanghai）。此处理器强制以 UTC Calendar 读写，保证落库值恒为 UTC，
 * 与 JDBC 连接参数无关、与 JVM 默认时区无关。
 *
 * Calendar 每调用新建（而非共享 static）：MyBatis 复用同一 handler 实例，JDBC 驱动可能改动 Calendar，
 * 共享可变实例在并发下有线程安全隐患。
 */
@MappedTypes(Instant.class)
public class UtcInstantTypeHandler extends BaseTypeHandler<Instant> {

    private static Calendar utcCalendar() {
        return Calendar.getInstance(TimeZone.getTimeZone("UTC"));
    }

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, Instant parameter, JdbcType jdbcType)
            throws SQLException {
        ps.setTimestamp(i, Timestamp.from(parameter), utcCalendar());
    }

    @Override
    public Instant getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return toInstant(rs.getTimestamp(columnName, utcCalendar()));
    }

    @Override
    public Instant getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return toInstant(rs.getTimestamp(columnIndex, utcCalendar()));
    }

    @Override
    public Instant getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return toInstant(cs.getTimestamp(columnIndex, utcCalendar()));
    }

    private Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
