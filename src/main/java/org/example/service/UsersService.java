package org.example.service;

import com.baomidou.mybatisplus.extension.service.IService;
import org.example.entity.Users;

public interface UsersService extends IService<Users> {
    /**
     * 用户注册
     * @param users 用户信息
     * @return 返回新用户id
     */
    Long register(Users users);



    /**
     * 登录，根据手机号查询，校验密码，校验审核状态
     * @param phone 手机号
     * @param rawPassword 原始明文密码
     * @return 用户实体；登录失败返回null
     */
    Users login(String phone,String rawPassword);
}
