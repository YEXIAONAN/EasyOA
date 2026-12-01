package com.easyoa.security.dto;

import java.util.List;

/** 确认时一次性返回明文恢复码；后续状态接口只返回剩余数量。 */
public record MfaConfirmationView(boolean enabled, List<String> recoveryCodes) {}
