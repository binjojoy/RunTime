package com.titandev.runtime.permission;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Platform-independent description of a settings intent, kept separate from {@code Intent}
 * construction so host unit tests can verify routing and fallback behaviour.
 */
public final class SettingsIntentSpec {

    private final String action;
    private final String data;
    private final String componentPackage;
    private final String componentClass;
    private final Map<String, String> extras;

    public SettingsIntentSpec(
            String action,
            String data,
            String componentPackage,
            String componentClass,
            Map<String, String> extras) {
        this.action = action;
        this.data = data;
        this.componentPackage = componentPackage;
        this.componentClass = componentClass;
        this.extras = extras == null || extras.isEmpty()
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(extras));
    }

    public String getAction() {
        return action;
    }

    public String getData() {
        return data;
    }

    public String getComponentPackage() {
        return componentPackage;
    }

    public String getComponentClass() {
        return componentClass;
    }

    public Map<String, String> getExtras() {
        return extras;
    }

    public boolean isExplicitComponent() {
        return componentPackage != null && componentClass != null;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SettingsIntentSpec)) {
            return false;
        }
        SettingsIntentSpec that = (SettingsIntentSpec) other;
        return Objects.equals(action, that.action)
                && Objects.equals(data, that.data)
                && Objects.equals(componentPackage, that.componentPackage)
                && Objects.equals(componentClass, that.componentClass)
                && Objects.equals(extras, that.extras);
    }

    @Override
    public int hashCode() {
        return Objects.hash(action, data, componentPackage, componentClass, extras);
    }

    @Override
    public String toString() {
        return "SettingsIntentSpec{action='" + action + '\''
                + ", data='" + data + '\''
                + ", componentPackage='" + componentPackage + '\''
                + ", componentClass='" + componentClass + '\''
                + ", extras=" + extras + '}';
    }
}
