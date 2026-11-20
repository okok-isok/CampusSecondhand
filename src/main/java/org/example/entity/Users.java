package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.time.LocalDateTime;
import com.fasterxml.jackson.annotation.JsonProperty;

@Data
@TableName("users") // 复数users！！！
public class Users {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String role;
    private String name;
    private String phone;
    @JsonProperty(value = "password", access = JsonProperty.Access.WRITE_ONLY)
    private String passwordHash; // 数据库 password_hash，不是password！！
    private String email;
    private String city;
    private String gender;
    private String bankAccount;
    private String shopName;
    private String licenseFileId;
    private String identityFileId;
    private Integer merchantLevel;
    private String auditStatus;
    private String auditReason;
    private Long auditedBy;
    private LocalDateTime auditedAt;
    private LocalDateTime deletedAt;
    private LocalDateTime createdAt;
}
