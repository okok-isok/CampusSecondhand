package org.example.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.example.entity.Users;
import org.example.mapper.UsersMapper;
import org.example.service.UsersService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import org.example.entity.Wallets;
import org.example.mapper.WalletsMapper;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UsersServiceImpl extends ServiceImpl<UsersMapper, Users> implements UsersService {

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    private final WalletsMapper walletsMapper;
    private final org.example.service.RegistrationFileService registrationFiles;

    public UsersServiceImpl(WalletsMapper walletsMapper, org.example.service.RegistrationFileService registrationFiles) {
        this.walletsMapper = walletsMapper;
        this.registrationFiles = registrationFiles;
    }

    @Override
    @Transactional
    public Long register(Users users) {
        // 1.校验手机号唯一
        long count = lambdaQuery().eq(Users::getPhone, users.getPhone()).count();
        if(count > 0){
            throw new org.springframework.dao.DuplicateKeyException("该手机号已经注册");
        }
        // 2.密码BCrypt加密存入passwordHash
        String hash = passwordEncoder.encode(users.getPasswordHash());
        users.setPasswordHash(hash);
        // 3.注册后状态：待审核 PENDING
        users.setAuditStatus("PENDING");
        // 注册不能由客户端设置主键、审核信息或删除状态。
        users.setId(null);
        users.setMerchantLevel(null);
        users.setAuditReason(null);
        users.setAuditedBy(null);
        users.setAuditedAt(null);
        users.setDeletedAt(null);
        users.setCreatedAt(null);
        // 保存用户
        boolean save = save(users);
        if(!save){
            throw new RuntimeException("用户注册保存失败");
        }
        // 用户保存后才有用户 ID；证件绑定与用户、钱包创建共用注册事务，失败一起回滚。
        if ("MERCHANT".equals(users.getRole())) {
            registrationFiles.bind(users.getLicenseFileId(), "LICENSE", users.getId());
            registrationFiles.bind(users.getIdentityFileId(), "IDENTITY", users.getId());
        }
        // 注册时同时创建钱包；未显式设置的余额、冻结额和积分由数据库默认值初始化。
        Wallets wallet = new Wallets();
        wallet.setUserId(users.getId());

        if (walletsMapper.insert(wallet) != 1) {
            throw new IllegalStateException("创建钱包失败");
        }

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
            throw new IllegalStateException("账号尚未审核通过，禁止登录");
        }
        return user;
    }
}
