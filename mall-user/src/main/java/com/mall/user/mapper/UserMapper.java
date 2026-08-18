package com.mall.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mall.user.entity.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface UserMapper extends BaseMapper<User> {
    @Select("SELECT id, username, password, phone, status FROM `user` WHERE username = #{username} AND is_deleted = 0 LIMIT 1")
    User selectByUsernameForLogin(String username);
}
