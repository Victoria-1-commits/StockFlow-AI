package io.stockflow.mapper;

import io.stockflow.model.Models.*;
import org.apache.ibatis.annotations.*;
import java.math.BigDecimal;
import java.util.List;

@Mapper
public interface OrderMapper {
    String COLUMNS = "id,user_id,request_hash,total,status,recipient,address,phone,created_at";

    @Select("SELECT " + COLUMNS + " FROM orders WHERE user_id=#{userId} AND request_key=#{key}")
    OrderRow byRequest(long userId, String key);

    @Select("SELECT " + COLUMNS + " FROM orders WHERE id=#{id}")
    OrderRow byId(String id);

    @Select("SELECT " + COLUMNS + " FROM orders WHERE id=#{id} FOR UPDATE")
    OrderRow lock(String id);

    @Insert("""
        INSERT INTO orders(id,user_id,request_key,request_hash,total,status,recipient,address,phone)
        VALUES(#{id},#{userId},#{key},#{hash},#{total},'PENDING_PAYMENT',#{body.recipient},#{body.address},#{body.phone})
        """)
    void insert(String id, long userId, String key, String hash, BigDecimal total, CreateOrder body);

    @Insert("""
        INSERT INTO order_item(order_id,product_id,product_name,unit_price,quantity)
        VALUES(#{id},#{item.productId},#{item.productName},#{item.unitPrice},#{item.quantity})
        """)
    void insertItem(String id, Item item);

    @Select("SELECT product_id,product_name,unit_price,quantity FROM order_item WHERE order_id=#{id} ORDER BY product_id")
    List<Item> items(String id);

    @Update("UPDATE orders SET status=#{status} WHERE id=#{id}")
    void status(String id, OrderStatus status);

    @Select("""
        <script>SELECT id,user_id,request_hash,total,status,recipient,address,phone,created_at FROM orders
        <where><if test="owner != null">user_id=#{owner}</if><if test="status != null">AND status=#{status}</if></where>
        ORDER BY created_at DESC,id DESC LIMIT #{size} OFFSET #{offset}</script>
        """)
    List<OrderRow> list(Long owner, int offset, int size, OrderStatus status);
}

