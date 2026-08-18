package com.mall.user.dto;

public record LoginResponse(String accessToken, String refreshToken, Long userId, String username) {
}
