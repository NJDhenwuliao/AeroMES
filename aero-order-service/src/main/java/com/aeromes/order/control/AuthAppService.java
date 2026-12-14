package com.aeromes.order.control;
import com.aeromes.common.context.LoginUser;
import com.aeromes.common.exception.*;
import com.aeromes.common.util.JwtUtil;
import com.aeromes.order.domain.SystemUser;
import com.aeromes.order.mapper.SystemUserMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.MessageDigest;
import java.util.*;

@Service
@RequiredArgsConstructor
public class AuthAppService {
    private final SystemUserMapper userMapper;
    @Value("${aero.jwt.secret}") private String secret;
    @Value("${aero.jwt.expire-seconds:7200}") private long expire;

    public Map<String, Object> login(String account, String password) {
        SystemUser user = userMapper.selectOne(new LambdaQueryWrapper<SystemUser>()
                .and(w -> w.eq(SystemUser::getUsername, account).or().eq(SystemUser::getEmpNo, account)));
        if (user == null || !Boolean.TRUE.equals(user.getEnabled()) || !matches(password, user)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "工号或密码错误");
        }
        LoginUser identity = new LoginUser();
        identity.setUserId(user.getId()); identity.setUsername(user.getUsername()); identity.setEmpNo(user.getEmpNo());
        identity.setEmpName(user.getEmpName()); identity.setRoles(LoginUser.parseRoles(user.getRoles())); identity.setWorkshop(user.getWorkshop());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("token", JwtUtil.sign(identity, secret, expire));
        result.put("userId", user.getId()); result.put("username", user.getUsername()); result.put("empNo", user.getEmpNo());
        result.put("empName", user.getEmpName()); result.put("roles", identity.getRoles()); result.put("workshop", user.getWorkshop());
        return result;
    }

    private boolean matches(String password, SystemUser user) {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), Base64.getDecoder().decode(user.getPasswordSalt()), 210000, 256);
        try {
            byte[] actual = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            return MessageDigest.isEqual(actual, Base64.getDecoder().decode(user.getPasswordHash()));
        } catch (java.security.GeneralSecurityException e) { throw new IllegalStateException("密码校验不可用", e); }
        finally { spec.clearPassword(); }
    }
}
