package com.mall.user.service;

import com.mall.user.dto.LoginRequest;
import com.mall.user.dto.LoginResponse;
import com.mall.user.dto.RegisterRequest;
import com.mall.user.dto.UserInfoResponse;

public interface UserService {
    void register(RegisterRequest request);

    LoginResponse login(LoginRequest request);

    LoginResponse refresh(String refreshToken);

    UserInfoResponse getUserInfo(Long userId);

    void logout(Long userId);
}
