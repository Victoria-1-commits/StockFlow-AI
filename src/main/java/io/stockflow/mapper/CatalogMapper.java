package io.stockflow.mapper;

import io.stockflow.model.Models.*;
import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface CatalogMapper {
    String COLUMNS = "id,sku,name,description,price,status,created_at,updated_at";

    @Insert("INSERT INTO product(sku,name,description,price) VALUES(#{sku},#{name},#{description},#{price})")
    void insert(ProductInput product);

    @Select("SELECT id FROM product WHERE sku=#{sku}")
    long idBySku(String sku);

    @Update("UPDATE product SET sku=#{input.sku},name=#{input.name},description=#{input.description},price=#{input.price} WHERE id=#{id}")
    void update(long id, ProductInput input);

    @Update("UPDATE product SET status=#{status} WHERE id=#{id}")
    void status(long id, ProductStatus status);

    @Select("SELECT " + COLUMNS + " FROM product WHERE id=#{id}")
    Product byId(long id);

    @Select("SELECT " + COLUMNS + " FROM product WHERE id=#{id} FOR SHARE")
    Product forPurchase(long id);

    @Select("""
        <script>SELECT id,sku,name,description,price,status,created_at,updated_at FROM product WHERE 1=1
        <if test="!all">AND status='ACTIVE'</if>
        <if test="pattern != null">AND name LIKE #{pattern} ESCAPE '!'</if>
        ORDER BY id DESC LIMIT #{size} OFFSET #{offset}</script>
        """)
    List<Product> list(boolean all, String pattern, int offset, int size);

    @Insert("INSERT INTO inventory(product_id,available_stock) VALUES(#{id},0)")
    void initStock(long id);

    @Select("SELECT product_id,available_stock,reserved_stock,version FROM inventory WHERE product_id=#{id}")
    Inventory stock(long id);

    @Update("""
        UPDATE inventory SET available_stock=available_stock+#{delta},version=version+1
        WHERE product_id=#{id} AND available_stock >= -#{delta}
        """)
    int change(long id, long delta);

    @Insert("""
        INSERT INTO inventory_log(product_id,order_id,actor,delta,reason)
        VALUES(#{id},#{orderId,jdbcType=CHAR},#{actor},#{delta},#{reason})
        """)
    void log(long id, String orderId, long actor, long delta, String reason);

    @Select("""
        SELECT id,product_id,order_id,actor,delta,reserved_delta,reason,created_at FROM inventory_log
        WHERE product_id=#{id} ORDER BY id DESC LIMIT #{size} OFFSET #{offset}
        """)
    List<StockChange> history(long id, int offset, int size);
}


