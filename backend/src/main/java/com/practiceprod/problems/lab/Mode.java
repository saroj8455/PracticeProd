package com.practiceprod.problems.lab;

import com.practiceprod.common.error.BadRequestException;

import java.util.Locale;

/** Which version of a lab problem to run: the broken one or the fixed one. */
public enum Mode {
    BROKEN, FIXED;

    public static Mode parse(String value) {
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException e) {
            throw new BadRequestException("mode must be 'broken' or 'fixed'");
        }
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }
}
