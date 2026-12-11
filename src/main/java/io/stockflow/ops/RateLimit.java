package io.stockflow.ops;

import io.stockflow.web.Api.Fault;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import java.util.List;
import static io.stockflow.web.Api.Error.*;

@Component
public class RateLimit {
    private static final DefaultRedisScript<Long> WINDOW = new DefaultRedisScript<>("""
        local count = redis.call('INCR', KEYS[1])
        if count == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end
        return count
        """, Long.class);
    private final StringRedisTemplate redis;

    public RateLimit(StringRedisTemplate redis) { this.redis=redis; }

    public void check(String area,long actor,int maximum,boolean failClosed) {
        try {
            Long count=redis.execute(WINDOW,List.of("stockflow:limit:"+area+":"+actor),"60000");
            if (count!=null && count>maximum) throw new Fault(RATE_LIMITED);
        } catch (DataAccessException error) {
            if (failClosed) throw new Fault(DATABASE_BUSY);
        }
    }
}
