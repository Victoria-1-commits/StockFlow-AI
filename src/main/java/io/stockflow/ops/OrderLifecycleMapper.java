package io.stockflow.ops;

import org.apache.ibatis.annotations.*;

@Mapper
public interface OrderLifecycleMapper {
    @Update("""
        UPDATE inventory SET available_stock=available_stock-#{qty},reserved_stock=reserved_stock+#{qty},version=version+1
        WHERE product_id=#{product} AND available_stock>=#{qty}
        """)
    int reserve(long product,int qty);

    @Update("""
        UPDATE inventory SET available_stock=available_stock+#{release},reserved_stock=reserved_stock-#{qty},version=version+1
        WHERE product_id=#{product} AND reserved_stock>=#{qty}
        """)
    int settle(long product,int qty,int release);

    @Insert("""
        INSERT INTO order_status_history(order_id,actor,old_status,new_status)
        VALUES(#{id},#{actor},#{oldStatus,jdbcType=VARCHAR},#{newStatus})
        """)
    void history(String id,long actor,String oldStatus,String newStatus);

    @Insert("""
        INSERT INTO inventory_log(product_id,order_id,actor,delta,reserved_delta,reason)
        VALUES(#{product},#{order},#{actor},#{available},#{reserved},#{reason})
        """)
    void movement(long product,String order,long actor,int available,int reserved,String reason);

    @Select("SELECT COUNT(*) FROM orders WHERE id=#{id} AND status='PENDING_PAYMENT' AND updated_at<=UTC_TIMESTAMP()-INTERVAL 30 MINUTE")
    int expired(String id);
}

