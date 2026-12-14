package com.aeromes.order.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

@Data
@TableName("aero_user")
public class SystemUser {
    @TableId(type = IdType.AUTO) private Long id;
    private String username;
    private String empNo;
    private String empName;
    private String roles;
    private String workshop;
    private String passwordSalt;
    private String passwordHash;
    private Boolean enabled;
}
