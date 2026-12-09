package com.apiprobe.util;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.apiprobe.dto.KeyValueDto;
import com.apiprobe.exception.AppException;
import com.apiprobe.exception.ErrorCode;

/**
 * Replaces {{variable}} placeholders with values from the selected environment.
 *
 * Example:
 *   text   = "{{base_url}}/api/{{api_version}}/users"
 *   vars   = { base_url: "http://localhost:8080", api_version: "v1" }
 *   result = "http://localhost:8080/api/v1/users"
 *
 * If a placeholder has no matching variable we fail fast with a clear
 * message instead of sending a URL that literally contains "{{name}}".
 */
public final class VariableResolver {

    // Variable names: letters, digits, dot, dash and underscore.
    private static final Pattern VARIABLE = Pattern.compile("\\{\\{([a-zA-Z0-9_.\\-]+)}}");

    private VariableResolver() {
        // utility class: no instances allowed
    }

    /**
     * Resolves every {{name}} occurrence in the given text.
     *
     * @throws AppException MISSING_VARIABLE when a placeholder has no value
     */
    public static String resolve(String text, Map<String, String> variables) {
        if (text == null || text.isEmpty() || variables == null || variables.isEmpty()) {
            return text;
        }
        Matcher matcher = VARIABLE.matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            if (!variables.containsKey(name)) {
                throw new AppException(ErrorCode.MISSING_VARIABLE,
                        "Environment variable '" + name + "' is not defined in the selected environment.");
            }
            String value = variables.get(name);
            if (value == null) {
                throw new AppException(ErrorCode.MISSING_VARIABLE,
                        "Environment variable '" + name + "' is a secret without a value for this execution. Enter it before sending.");
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    /** Convenience overload for key/value rows (resolves both key and value). */
    public static void resolveInPlace(List<KeyValueDto> rows, Map<String, String> variables) {
        if (rows == null || variables == null || variables.isEmpty()) {
            return;
        }
        for (KeyValueDto row : rows) {
            row.setKey(resolve(row.getKey(), variables));
            row.setValue(resolve(row.getValue(), variables));
        }
    }
}
