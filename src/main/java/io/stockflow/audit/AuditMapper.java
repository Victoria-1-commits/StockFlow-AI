package io.stockflow.audit;

import io.stockflow.model.Models.Audit;
import org.apache.ibatis.annotations.*;
import java.time.Instant;
import java.util.List;

@Mapper
public interface AuditMapper {
    @Insert("""
        INSERT INTO audit_log(actor,roles,action,resource,resource_id,request_id,outcome,failure,elapsed_ms)
        VALUES(#{actor,jdbcType=BIGINT},#{roles},#{action},#{resource},#{resourceId,jdbcType=VARCHAR},
               #{requestId},#{outcome},#{failure,jdbcType=VARCHAR},#{elapsedMs})
        """)
    void insert(Audit event);

    @Select("""
        <script>SELECT id,actor,roles,action,resource,resource_id,request_id,outcome,failure,elapsed_ms,created_at
        FROM audit_log
        <where>
        <if test="actor != null">AND actor=#{actor}</if>
        <if test="action != null">AND action=#{action}</if>
        <if test="from != null">AND created_at &gt;= #{from}</if>
        <if test="until != null">AND created_at &lt; #{until}</if>
        </where>
        ORDER BY created_at DESC,id DESC LIMIT #{size} OFFSET #{offset}</script>
        """)
    List<Audit> list(Long actor, String action, Instant from, Instant until, int offset, int size);
}
