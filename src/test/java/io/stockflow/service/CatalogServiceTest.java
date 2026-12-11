package io.stockflow.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.stockflow.mapper.CatalogMapper;
import io.stockflow.model.Models.*;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.core.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CatalogServiceTest {
    private final CatalogMapper mapper = mock(CatalogMapper.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String,String> values = mock(ValueOperations.class);
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final CatalogService service = new CatalogService(mapper,redis,json);
    private final Product product = new Product(1,"DEMO","Cup","",BigDecimal.ONE, ProductStatus.ACTIVE,
        Instant.EPOCH,Instant.EPOCH);
    private final String key = CatalogService.key(1);

    @BeforeEach void setup() {
        when(redis.opsForValue()).thenReturn(values);
    }

    @Test void hitSkipsMySql() throws Exception {
        when(values.get(key)).thenReturn(json.writeValueAsString(product));
        assertEquals(product,service.detail(1,false));
        verifyNoInteractions(mapper);
    }

    @Test void missReadsMySqlAndPopulatesCache() {
        when(mapper.byId(1)).thenReturn(product);
        assertEquals(product,service.detail(1,false));
        verify(values).set(eq(key),anyString(),any(Duration.class));
    }

    @Test void mutationInvalidatesOnlyAfterCommit() {
        when(mapper.byId(1)).thenReturn(product);
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.status(1,ProductStatus.ACTIVE);
            verify(redis,never()).delete(key);
            TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCommit());
            verify(redis).delete(key);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test void missingProductUsesNegativeCache() {
        assertThrows(io.stockflow.web.Api.Fault.class,() -> service.detail(1,false));
        verify(values).set(eq(key),eq("-"),any(Duration.class));
        when(values.get(key)).thenReturn("-");
        assertThrows(io.stockflow.web.Api.Fault.class,() -> service.detail(1,false));
        verify(mapper,times(1)).byId(1);
    }

    @Test void masksIdentifiers() {
        assertEquals("138****5678",Masking.phone("13812345678"));
        assertEquals("zh***@example.com",Masking.email("zhangsan@example.com"));
        assertEquals("***@example.com",Masking.email("z@example.com"));
        assertEquals("张*",Masking.name("张三"));
        assertEquals("***",Masking.address("虚构路 5 号"));
    }
}
