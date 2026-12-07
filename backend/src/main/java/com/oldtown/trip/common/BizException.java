package com.oldtown.trip.common;

/**
 * 业务异常。抛出后由 GlobalExceptionHandler 统一转成 ApiResponse。
 *
 * <p>注意：外部依赖（高德 / AI / 天气）不可用时不要抛出本异常直接冒到前端，
 * 而应该在上层做降级。本异常用于"确实没法继续"的场景。
 */
public class BizException extends RuntimeException {

    private final int code;

    public BizException(String message) {
        this(500, message);
    }

    public BizException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
