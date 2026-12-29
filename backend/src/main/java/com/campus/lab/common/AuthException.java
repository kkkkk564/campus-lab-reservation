package com.campus.lab.common;

/**
 * 权限不足（403）。
 *
 * 与 BizException（业务失败，400）区分开：前者代表「身份不允许」，后者代表「参数/状态不允许」。
 * 前端对两者都只会弹 msg，但协议层语义正确，也便于日后接入网关或审计。
 *
 * 当前唯一抛出点是 {@code Auths.requireAdmin}：Controller 在进服务层之前先校验角色，
 * 保证「角色判断」收敛到一处，而不是散落在各个 Service 里。
 */
public class AuthException extends RuntimeException {

    public AuthException(String message) {
        super(message);
    }
}
