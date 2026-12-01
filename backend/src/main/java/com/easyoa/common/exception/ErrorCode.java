package com.easyoa.common.exception;

import org.springframework.http.HttpStatus;

/**
 * 业务错误码目录。
 *
 * <p>约定：
 * <ul>
 *   <li>每个错误码映射一个明确的 HTTP 状态；</li>
 *   <li>message 为可直接返回给最终用户的中文提示，不包含任何内部实现细节；</li>
 *   <li>新增错误码必须同时被前端错误处理覆盖（见前端 api/errors.ts）。</li>
 * </ul>
 */
public enum ErrorCode {

    // --- 通用 ---
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "请求参数不合法"),
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "字段校验未通过"),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "未登录或会话已失效"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "用户名或密码错误"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "没有权限执行该操作"),
    ACCOUNT_DISABLED(HttpStatus.FORBIDDEN, "账号已被禁用，请联系管理员"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "资源不存在或无权访问"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "请求方法不被支持"),
    CONFLICT(HttpStatus.CONFLICT, "操作与当前数据状态冲突"),
    PAYLOAD_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "请求体过大"),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "不支持的内容类型"),
    PASSWORD_POLICY_VIOLATION(HttpStatus.UNPROCESSABLE_ENTITY, "密码强度不符合安全策略"),
    UNPROCESSABLE(HttpStatus.UNPROCESSABLE_ENTITY, "请求无法被处理"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "操作过于频繁，请稍后再试"),
    LOGIN_BLOCKED(HttpStatus.TOO_MANY_REQUESTS, "失败次数过多，账号已被临时锁定，请稍后再试"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "服务器内部错误，请稍后再试"),

    // --- 认证 / 会话 ---
    SESSION_EXPIRED(HttpStatus.UNAUTHORIZED, "会话已失效，请重新登录"),
    PASSWORD_MISMATCH(HttpStatus.UNPROCESSABLE_ENTITY, "当前密码不正确"),

    // --- 首次初始化 ---
    SETUP_ALREADY_COMPLETED(HttpStatus.CONFLICT, "系统已完成初始化，无法重复执行"),
    USERNAME_TAKEN(HttpStatus.CONFLICT, "用户名已被占用"),

    // --- 任务（Phase 4）：依赖阻塞需要前端触发「忽略依赖并开始」流程 ---
    TASK_BLOCKED_BY_DEPENDENCIES(HttpStatus.CONFLICT, "当前任务仍有未完成的前置依赖"),

    // --- 安全（Phase 8）：TOTP / 高危操作 ---
    // 动态口令类错误使用 422 而非 401：登录页需要停留在表单内提示，
    // 不能被前端全局 401 处理器当成「会话失效」而清空页面状态。
    TOTP_REQUIRED(HttpStatus.UNPROCESSABLE_ENTITY, "该账号已启用动态口令，请输入 6 位验证码"),
    TOTP_INVALID(HttpStatus.UNPROCESSABLE_ENTITY, "动态验证码不正确或已过期"),
    TOTP_SECRET_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "动态口令密钥无法读取，请联系管理员核对加密配置或使用恢复码"),
    MFA_RECOVERY_INVALID(HttpStatus.UNPROCESSABLE_ENTITY, "恢复码无效或已使用"),
    MFA_RECOVERY_REQUIRED(HttpStatus.UNPROCESSABLE_ENTITY, "账号恢复尚未完成，请使用另一枚未使用的恢复码继续绑定"),
    TOTP_ALREADY_ENABLED(HttpStatus.CONFLICT, "动态口令已绑定，请勿重复操作"),
    TOTP_NOT_ENABLED(HttpStatus.CONFLICT, "当前账号尚未绑定动态口令"),
    MFA_SETUP_REQUIRED(HttpStatus.FORBIDDEN, "当前会话仅用于动态口令绑定，请完成绑定后重新登录"),
    MFA_REQUIRED(HttpStatus.FORBIDDEN, "执行高危操作前请先绑定动态口令"),
    SENSITIVE_OPERATION_DENIED(HttpStatus.FORBIDDEN, "该高危操作仅限 ROOT 执行"),
    CONFIRMATION_MISMATCH(HttpStatus.UNPROCESSABLE_ENTITY, "最终确认口令不正确"),
    REASON_REQUIRED(HttpStatus.UNPROCESSABLE_ENTITY, "请填写操作原因（不少于 8 个字符）");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    ErrorCode(HttpStatus httpStatus, String defaultMessage) {
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus httpStatus() {
        return httpStatus;
    }

    public String defaultMessage() {
        return defaultMessage;
    }
}
