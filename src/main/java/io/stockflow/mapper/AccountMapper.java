package io.stockflow.mapper;

import io.stockflow.model.Models.*;
import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface AccountMapper {
    @Insert("INSERT INTO sys_user(username,password_hash,email,phone) VALUES(#{name},#{hash},#{contact.email},#{contact.phone})")
    void insert(String name, String hash, Contact contact);

    @Select("SELECT id,username,password_hash,email,phone,enabled FROM sys_user WHERE username=#{name}")
    UserRow byName(String name);

    @Select("SELECT id,username,password_hash,email,phone,enabled FROM sys_user WHERE id=#{id}")
    UserRow byId(long id);

    @Select("SELECT enabled FROM sys_user WHERE id=#{id} FOR UPDATE")
    Boolean lockEnabled(long id);

    @Insert("INSERT INTO sys_user_role(user_id,role_code) VALUES(#{id},#{role})")
    void addRole(long id, Role role);

    @Delete("DELETE FROM sys_user_role WHERE user_id=#{id}")
    void clearRoles(long id);

    @Select("SELECT role_code FROM sys_user_role WHERE user_id=#{id} ORDER BY role_code")
    List<String> roles(long id);

    @Select("""
        SELECT DISTINCT rp.permission_code FROM sys_user_role ur
        JOIN sys_role_permission rp ON ur.role_code=rp.role_code WHERE ur.user_id=#{id}
        """)
    List<String> permissions(long id);

    @Update("UPDATE sys_user SET email=#{contact.email},phone=#{contact.phone} WHERE id=#{id}")
    void update(long id, Contact contact);

    @Update("UPDATE sys_user SET enabled=#{enabled} WHERE id=#{id}")
    void setEnabled(long id, boolean enabled);
}
