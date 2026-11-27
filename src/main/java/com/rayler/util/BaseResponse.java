package com.rayler.util;

import com.rayler.common.base.ErrorCode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.LinkedHashMap;
import java.util.Map;

public final class BaseResponse {
    private BaseResponse() {}

    public static ResponseEntity<Map<String, Object>> ok(Object body, String msg) {
        return response(body, msg, HttpStatus.OK, null);
    }

    public static ResponseEntity<Map<String, Object>> created(Object body, String msg) {
        return response(body, msg, HttpStatus.CREATED, null);
    }

    public static ResponseEntity<Map<String, Object>> response(
            Object body, String msg, HttpStatus status, ErrorCode errorCode
    ) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("msg", msg);
        response.put("response", body);
        response.put("erCode", errorCode);
        return ResponseEntity.status(status).body(response);
    }
}
