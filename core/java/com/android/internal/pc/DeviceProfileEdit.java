/*
 * Copyright (C) 2026 The LineageOS for PCs Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.internal.pc;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.text.TextUtils;
import android.util.Slog;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The user's edits of a device profile: which fields can be edited, what each field accepts and
 * how the edits are stored in {@code Settings.Secure.PC_DEVICE_PROFILE_EDITS}.
 *
 * <p>These values become {@code Build.*}, the {@code ro.product.*} properties and the fingerprint
 * the Play services send, so a bad one can cost the person their Google sign-in. Each field takes
 * only what Android takes for it (CDD 3.2.2 build parameters): no spaces in brand, device, product,
 * build id, hardware and bootloader, the fingerprint in its own format, the patch level as a real
 * date, and every value short enough for a system property. A stored edit that does not pass is
 * ignored and its field keeps the profile value; a profile with no edits is used as shipped.
 *
 * @hide
 */
public final class DeviceProfileEdit {
    private static final String TAG = "PcMobileMode";

    /** The profile the stored edits belong to. Edits of another profile are not applied. */
    private static final String KEY_BASE = "Base";

    public static final String BRAND = "Build.BRAND";
    public static final String MANUFACTURER = "Build.MANUFACTURER";
    public static final String MODEL = "Build.MODEL";
    public static final String DEVICE = "Build.DEVICE";
    public static final String PRODUCT = "Build.PRODUCT";
    public static final String FINGERPRINT = "Build.FINGERPRINT";
    public static final String ID = "Build.ID";
    public static final String HARDWARE = "Build.HARDWARE";
    public static final String BOOTLOADER = "Build.BOOTLOADER";
    public static final String SECURITY_PATCH = "Build.SECURITY_PATCH";

    /** The value is accepted. */
    public static final int VALID = 0;
    /** Nothing but spaces. */
    public static final int ERROR_EMPTY = 1;
    /** Longer than {@link #MAX_LENGTH}. */
    public static final int ERROR_TOO_LONG = 2;
    /** A character other than a letter, digit, dot, dash or underscore (spaces too). */
    public static final int ERROR_NAME = 3;
    /** A character outside printable ASCII. */
    public static final int ERROR_TEXT = 4;
    /** Not brand/product/device:version/build id/number:type/tags. */
    public static final int ERROR_FINGERPRINT = 5;
    /** Not a real date written as year-month-day. */
    public static final int ERROR_DATE = 6;
    /** Not a field that can be edited, or one this profile does not set. */
    public static final int ERROR_FIELD = 7;

    /**
     * The longest value. A system property value of 92 bytes or more lives outside the property
     * record, and native code that reads it the old way ({@code __system_property_get}) gets an
     * error text instead of the value.
     */
    public static final int MAX_LENGTH = 91;

    private static final String NAME = "[A-Za-z0-9._-]+";
    private static final Pattern NAME_PATTERN = Pattern.compile(NAME);
    private static final Pattern TEXT_PATTERN = Pattern.compile("[\\x20-\\x7E]+");
    // brand/product/device:release/id/incremental:type/tags, as Build composes it.
    private static final Pattern FINGERPRINT_PATTERN = Pattern.compile(NAME + "/" + NAME + "/"
            + NAME + ":" + NAME + "/" + NAME + "/" + NAME + ":(user|userdebug|eng)/[A-Za-z0-9._,-]+");
    private static final Pattern DATE_PATTERN = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");

    /** What one field accepts. The value is already trimmed and not empty. */
    private interface Rule {
        int check(@NonNull String value);
    }

    private static final Rule NAME_RULE = value -> matches(NAME_PATTERN, value, ERROR_NAME);
    private static final Rule TEXT_RULE = value -> matches(TEXT_PATTERN, value, ERROR_TEXT);
    private static final Rule FINGERPRINT_RULE =
            value -> matches(FINGERPRINT_PATTERN, value, ERROR_FINGERPRINT);
    private static final Rule DATE_RULE = DeviceProfileEdit::checkDate;

    /** The editable fields, in the order the screen lists them, with their rule. */
    private static final Map<String, Rule> RULES = new LinkedHashMap<>();

    static {
        RULES.put(BRAND, NAME_RULE);
        RULES.put(MANUFACTURER, TEXT_RULE);
        RULES.put(MODEL, TEXT_RULE);
        RULES.put(DEVICE, NAME_RULE);
        RULES.put(PRODUCT, NAME_RULE);
        RULES.put(FINGERPRINT, FINGERPRINT_RULE);
        RULES.put(ID, NAME_RULE);
        RULES.put(HARDWARE, NAME_RULE);
        RULES.put(BOOTLOADER, NAME_RULE);
        RULES.put(SECURITY_PATCH, DATE_RULE);
    }

    private DeviceProfileEdit() {}

    /** The fields of this profile that can be edited: the editable ones the profile sets. */
    @NonNull
    public static List<String> listFields(@Nullable DeviceProfile profile) {
        final List<String> out = new ArrayList<>();
        if (profile == null) {
            return out;
        }
        RULES.keySet().stream().filter(key -> profile.get(key) != null).forEach(out::add);
        return out;
    }

    /** {@link #VALID} or the first error of this value for this field. Spaces around are cut. */
    public static int check(@NonNull String key, @Nullable String value) {
        final Rule rule = RULES.get(key);
        if (rule == null) {
            return ERROR_FIELD;
        }
        final String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) {
            return ERROR_EMPTY;
        }
        if (trimmed.length() > MAX_LENGTH) {
            return ERROR_TOO_LONG;
        }
        return rule.check(trimmed);
    }

    /**
     * The edits of this profile that pass {@link #check}, field to value, in screen order. Empty
     * when there are none, when they belong to another profile or when the profile is null.
     */
    @NonNull
    public static Map<String, String> read(@Nullable DeviceProfile profile,
            @Nullable String edits) {
        if (profile == null || TextUtils.isEmpty(edits)) {
            return Collections.emptyMap();
        }
        final Map<String, String> lines = parse(edits);
        if (!profile.getId().equals(lines.get(KEY_BASE))) {
            return Collections.emptyMap();
        }
        final Map<String, String> out = new LinkedHashMap<>();
        for (String key : listFields(profile)) {
            final String value = lines.get(key);
            if (value == null) {
                continue;
            }
            if (check(key, value) != VALID) {
                Slog.w(TAG, "Ignoring the edit of " + key + "; the profile value stays");
                continue;
            }
            out.put(key, value.trim());
        }
        return out;
    }

    /**
     * The text to store for these edits of this profile, or null when none differs from the
     * profile (then nothing is stored and the profile is used as shipped).
     *
     * @throws IllegalArgumentException if a value does not pass {@link #check} or the field is
     *         not one of {@link #listFields} for this profile.
     */
    @Nullable
    public static String write(@NonNull DeviceProfile profile, @NonNull Map<String, String> edits) {
        final List<String> fields = listFields(profile);
        final StringBuilder text = new StringBuilder();
        for (Map.Entry<String, String> edit : edits.entrySet()) {
            final String key = edit.getKey();
            if (!fields.contains(key) || check(key, edit.getValue()) != VALID) {
                throw new IllegalArgumentException("Invalid edit of " + key);
            }
            final String value = edit.getValue().trim();
            if (!value.equals(profile.get(key))) {
                text.append(key).append('=').append(value).append('\n');
            }
        }
        if (text.length() == 0) {
            return null;
        }
        return KEY_BASE + '=' + profile.getId() + '\n' + text;
    }

    /**
     * The profile with the valid edits applied, or the same profile object when there are none,
     * so a person who never edits gets exactly the shipped profile.
     */
    @Nullable
    public static DeviceProfile apply(@Nullable DeviceProfile profile, @Nullable String edits) {
        final Map<String, String> values = read(profile, edits);
        return values.isEmpty() ? profile : profile.withValues(values);
    }

    // One "key=value" per line; the value is everything after the first '=' (a model may hold
    // one).
    private static Map<String, String> parse(String edits) {
        final Map<String, String> out = new HashMap<>();
        for (String line : edits.split("\n")) {
            final int equals = line.indexOf('=');
            if (equals > 0) {
                out.put(line.substring(0, equals).trim(), line.substring(equals + 1));
            }
        }
        return out;
    }

    private static int matches(Pattern pattern, String value, int error) {
        return pattern.matcher(value).matches() ? VALID : error;
    }

    // ISO_LOCAL_DATE resolves strictly, so 2026-02-30 is refused too.
    private static int checkDate(String value) {
        if (!DATE_PATTERN.matcher(value).matches()) {
            return ERROR_DATE;
        }
        try {
            LocalDate.parse(value);
            return VALID;
        } catch (DateTimeParseException e) {
            return ERROR_DATE;
        }
    }
}
