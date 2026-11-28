package dev.vfyjxf.cloudlib.gradle.style;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Per-project overrides for the JDT formatter profile the style plugin packages.
 */
public class CloudStyleExtension {

    private final Map<String, String> formatterSettings = new LinkedHashMap<>();

    /**
     * Overrides one JDT formatter setting for this project. The key may be the
     * full {@code org.eclipse.jdt.core.formatter.*} id or its suffix.
     */
    public void formatterSetting(String key, String value) {
        formatterSettings.put(key, value);
    }

    Map<String, String> formatterSettings() {
        return Collections.unmodifiableMap(formatterSettings);
    }

}
