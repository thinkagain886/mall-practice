package com.mall.user.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mall.common.constant.RedisKeys;
import com.mall.common.exception.BizException;
import com.mall.common.result.ResultCode;
import com.mall.user.config.JwtProperties;
import com.mall.user.dto.LoginRequest;
import com.mall.user.dto.LoginResponse;
import com.mall.user.dto.RegisterRequest;
import com.mall.user.dto.UserInfoResponse;
import com.mall.user.entity.User;
import com.mall.user.mapper.UserMapper;
import com.mall.user.service.UserService;
import com.mall.user.util.JwtUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {
    private final UserMapper userMapper;
    private final JwtUtil jwtUtil;
    private final JwtProperties jwtProperties;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Override
    public void register(RegisterRequest request) {
        Long count = userMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getUsername, request.username()));
        if (count != null && count > 0) {
            throw new BizException("用户名已存在");
        }
        User user = new User();
        user.setUsername(request.username());
        user.setPassword(passwordEncoder.encode(request.password()));
        user.setPhone(request.phone());
        user.setStatus(1);
        userMapper.insert(user);
        log.info("user registered userId={} username={}", user.getId(), user.getUsername());
    }

    @Override
    public LoginResponse login(LoginRequest request) {
        User full = userMapper.selectByUsernameForLogin(request.username());
        if (full == null || full.getPassword() == null || !passwordEncoder.matches(request.password(), full.getPassword())) {
            throw new BizException(ResultCode.UNAUTHORIZED.getCode(), "用户名或密码错误");
        }
        LoginResponse tokens = issueTokens(full);
        log.info("user login userId={}", full.getId());
        return tokens;
    }

    @Override
    public LoginResponse refresh(String refreshToken) {
        String hash = hashRt(refreshToken);
        String userIdStr = redisTemplate.opsForValue().get(RedisKeys.userRefreshIndex(hash));
        if (userIdStr == null || userIdStr.isBlank()) {
            throw new BizException(ResultCode.UNAUTHORIZED.getCode(), "refreshToken 无效或已登出");
        }
        Long userId = Long.parseLong(userIdStr);
        String current = redisTemplate.opsForValue().get(RedisKeys.userRefresh(userId));
        if (current == null || !current.equals(hash)) {
            throw new BizException(ResultCode.UNAUTHORIZED.getCode(), "refreshToken 已轮换");
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ResultCode.NOT_FOUND);
        }
        LoginResponse tokens = issueTokens(user);
        log.info("user refresh at userId={}", userId);
        return tokens;
    }

    @Override
    public UserInfoResponse getUserInfo(Long userId) {
        try {
            String cached = redisTemplate.opsForValue().get(RedisKeys.userInfo(userId));
            if (cached != null) {
                return objectMapper.readValue(cached, UserInfoResponse.class);
            }
        } catch (Exception ex) {
            log.warn("user cache read fail userId={}", userId, ex);
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ResultCode.NOT_FOUND);
        }
        UserInfoResponse resp = new UserInfoResponse(user.getId(), user.getUsername(), user.getPhone(), user.getStatus());
        try {
            redisTemplate.opsForValue().set(RedisKeys.userInfo(userId), objectMapper.writeValueAsString(resp), Duration.ofHours(1));
        } catch (Exception ex) {
            log.warn("user cache write fail userId={}", userId, ex);
        }
        return resp;
    }

    @Override
    public void logout(Long userId) {
        revokeRefresh(userId);
        log.info("user logout userId={}", userId);
    }

    private LoginResponse issueTokens(User user) {
        revokeRefresh(user.getId());
        String accessToken = jwtUtil.generateToken(user.getId());
        String refreshToken = UUID.randomUUID().toString().replace("-", "");
        String hash = hashRt(refreshToken);
        Duration ttl = Duration.ofMillis(jwtProperties.getRefreshExpirationMs());
        redisTemplate.opsForValue().set(RedisKeys.userRefresh(user.getId()), hash, ttl);
        redisTemplate.opsForValue().set(RedisKeys.userRefreshIndex(hash), String.valueOf(user.getId()), ttl);
        return new LoginResponse(accessToken, refreshToken, user.getId(), user.getUsername());
    }

    private void revokeRefresh(Long userId) {
        String oldHash = redisTemplate.opsForValue().get(RedisKeys.userRefresh(userId));
        if (oldHash != null) {
            redisTemplate.delete(RedisKeys.userRefreshIndex(oldHash));
        }
        redisTemplate.delete(RedisKeys.userRefresh(userId));
        redisTemplate.delete(RedisKeys.userToken(userId));
    }

    private static String hashRt(String refreshToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(refreshToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
