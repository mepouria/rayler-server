package com.rayler.util;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.regex.Pattern;

public final class PhoneNormalizer {
    private static final Pattern IR_MOBILE = Pattern.compile("^09\\d{9}$");

    private PhoneNormalizer() {}

    public static String normalize(String raw) {
        String value = raw == null ? "" : raw.trim().replace(" ", "").replace("-", "");
        if (value.startsWith("+98")) {
            value = "0" + value.substring(3);
        } else if (value.startsWith("98") && value.length() == 12) {
            value = "0" + value.substring(2);
        }
        if (!IR_MOBILE.matcher(value).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid_phone");
        }
        return value;
    }
}
