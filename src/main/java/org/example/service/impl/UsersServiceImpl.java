package org.example.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.example.entity.Users;
import org.example.mapper.UsersMapper;
import org.example.service.UsersService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class UsersServiceImpl extends ServiceImpl<UsersMapper, Users> implements UsersService {

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Override
    public Long register(Users users) {
        // 1.校验手机号唯一
        long count = lambdaQuery().eq(Users::getPhone, users.getPhone()).count();
        if(count > 0){
            throw new RuntimeException("该手机号已经注册");
        }
        // 2.密码BCrypt加密存入passwordHash
        String hash = passwordEncoder.encode(users.getPasswordHash());
        users.setPasswordHash(hash);
        // 3.注册后状态：待审核 PENDING
        users.setAuditStatus("PENDING");
        // 保存用户
        boolean save = save(users);
        if(!save){
            throw new RuntimeException("用户注册保存失败");
        }
        // ✅重要：注册成功之后，需要往wallets表插入钱包记录，这里先抛出，下一个钱包模块实现。
        return users.getId();
    }

    @Override
    public Users login(String phone, String rawPassword) {
        // 根据手机号查询用户
        Users user = lambdaQuery().eq(Users::getPhone, phone).one();
        if(user == null){
            return null;
        }
        // 判断是否逻辑删除（deleted_at不为null）
        if(user.getDeletedAt() != null){
            return null;
        }
        // 校验密码
        boolean match = passwordEncoder.matches(rawPassword, user.getPasswordHash());
        if(!match){
            return null;
        }
        // 校验：必须审核通过 APPROVED，否则禁止登录
        if(!"APPROVED".equals(user.getAuditStatus())){
            throw new RuntimeException("账号尚未审核通过，禁止登录");
        }
        return user;
    }
}
