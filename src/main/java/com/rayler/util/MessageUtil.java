package com.rayler.util;

import org.springframework.context.MessageSource;
import org.springframework.context.NoSuchMessageException;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

@Component
public class MessageUtil {
    private final MessageSource messageSource;

    public MessageUtil(MessageSource messageSource) {
        this.messageSource = messageSource;
    }

    /** Resolves a message key; falls back to the raw key when no translation exists. */
    public String get(String key) {
        return messageSource.getMessage(key, null, key, LocaleContextHolder.getLocale());
    }

    /** Resolves a message key with {0}, {1} ... placeholders. */
    public String format(String key, Object... args) {
        return messageSource.getMessage(key, args, key, LocaleContextHolder.getLocale());
    }

    /**
     * Resolves possibly-dynamic error codes such as "cannot_exceed_purchased_seats_5".
     * The trailing "_<number>" suffix is stripped, the base key is looked up and the
     * number is injected into the {0} placeholder of the Persian message.
     * Messages that are NOT codes at all (e.g. an already-formatted Persian text
     * thrown by a controller) are returned unchanged instead of failing with a
     * NoSuchMessageException - that used to turn a clean 400 into a 500.
     */
    public String resolveDynamic(String code) {
        if (code == null || code.isBlank()) return get("error.request-failed");
        String direct = lookup(code);
        if (direct != null) return direct;
        int idx = code.lastIndexOf('_');
        while (idx > 0) {
            String suffix = code.substring(idx + 1);
            String base = code.substring(0, idx);
            String baseMessage = lookup(base);
            if (baseMessage != null) {
                if (suffix.matches("\\d+")) {
                    return messageSource.getMessage(base, new Object[]{suffix}, baseMessage, LocaleContextHolder.getLocale());
                }
                return baseMessage;
            }
            idx = base.lastIndexOf('_');
        }
        return code;
    }

    /** Unknown keys resolve to null here instead of throwing NoSuchMessageException. */
    private String lookup(String code) {
        try {
            return messageSource.getMessage(code, null, null, LocaleContextHolder.getLocale());
        } catch (NoSuchMessageException missing) {
            return null;
        }
    }
}
