package com.titandev.runtime.ui.bus;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.titandev.runtime.data.local.entity.BusEntity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Android boundary for launching {@link AddBusActivity} and exchanging the shared
 * {@link BusFormResult} contract through {@code Intent} extras.
 */
public final class BusFormContract {

    private BusFormContract() {
    }

    @NonNull
    public static Intent manageBusIntent(@NonNull Context context,
                                         long busId,
                                         @Nullable String currentRouteId) {
        Intent intent = new Intent(context, AddBusActivity.class);
        intent.putExtra(BusFormHelper.EXTRA_PENDING_MODE, false);
        intent.putExtra(BusFormResult.KEY_BUS_ID, busId);
        if (currentRouteId != null && !currentRouteId.trim().isEmpty()) {
            intent.putExtra(BusFormHelper.EXTRA_CURRENT_ROUTE_ID, currentRouteId.trim());
        }
        return intent;
    }

    @NonNull
    public static Intent newBusIntent(@NonNull Context context,
                                      @Nullable String currentRouteId) {
        return manageBusIntent(context, 0L, currentRouteId);
    }

    @NonNull
    public static Intent pendingBusIntent(@NonNull Context context,
                                          @Nullable BusEntity draft,
                                          @Nullable String currentRouteId,
                                          @Nullable String corridorLabel) {
        return pendingBusIntent(context, draft, currentRouteId, corridorLabel, null);
    }

    @NonNull
    public static Intent pendingBusIntent(@NonNull Context context,
                                          @Nullable BusEntity draft,
                                          @Nullable String currentRouteId,
                                          @Nullable String corridorLabel,
                                          @Nullable List<String> draftRouteIds) {
        Intent intent = new Intent(context, AddBusActivity.class);
        intent.putExtra(BusFormHelper.EXTRA_PENDING_MODE, true);
        if (currentRouteId != null && !currentRouteId.trim().isEmpty()) {
            intent.putExtra(BusFormHelper.EXTRA_CURRENT_ROUTE_ID, currentRouteId.trim());
        }
        if (corridorLabel != null && !corridorLabel.trim().isEmpty()) {
            intent.putExtra(BusFormHelper.EXTRA_CORRIDOR_LABEL, corridorLabel.trim());
        }
        if (draft != null) {
            intent.putExtra(BusFormHelper.EXTRA_PENDING_DRAFT, true);
            List<String> routeIds = draftRouteIds != null
                    ? draftRouteIds : java.util.Collections.emptyList();
            BusFormResult draftExtras = BusFormResult.forBus(
                    draft,
                    draft.busId,
                    routeIds,
                    routeIds.size(),
                    false);
            copyExtras(intent, draftExtras.toExtrasMap());
        }
        return intent;
    }

    @Nullable
    public static BusFormResult readResult(@Nullable Intent data) {
        if (data == null) {
            return null;
        }
        Bundle bundle = data.getExtras();
        if (bundle == null) {
            return null;
        }
        Map<String, Object> extras = new LinkedHashMap<>();
        for (String key : bundle.keySet()) {
            extras.put(key, bundle.get(key));
        }
        return BusFormResult.fromExtrasMap(extras);
    }

    @NonNull
    public static Intent resultIntent(@NonNull BusFormResult result) {
        Intent intent = new Intent();
        copyExtras(intent, result.toExtrasMap());
        return intent;
    }

    public static boolean isPendingMode(@Nullable Intent intent) {
        return intent != null && intent.getBooleanExtra(BusFormHelper.EXTRA_PENDING_MODE, false);
    }

    public static long requestBusId(@Nullable Intent intent) {
        return intent != null ? intent.getLongExtra(BusFormResult.KEY_BUS_ID, 0L) : 0L;
    }

    @Nullable
    public static String requestCurrentRouteId(@Nullable Intent intent) {
        if (intent == null) {
            return null;
        }
        return BusFormHelper.trimToNull(intent.getStringExtra(BusFormHelper.EXTRA_CURRENT_ROUTE_ID));
    }

    public static boolean hasPendingDraft(@Nullable Intent intent) {
        return intent != null && intent.getBooleanExtra(BusFormHelper.EXTRA_PENDING_DRAFT, false);
    }

    @Nullable
    public static BusFormResult readPendingDraft(@Nullable Intent intent) {
        if (!hasPendingDraft(intent)) {
            return null;
        }
        Bundle bundle = intent.getExtras();
        if (bundle == null) {
            return null;
        }
        Map<String, Object> extras = new LinkedHashMap<>();
        for (String key : bundle.keySet()) {
            extras.put(key, bundle.get(key));
        }
        return BusFormResult.fromExtrasMap(extras);
    }

    private static void copyExtras(@NonNull Intent intent, @NonNull Map<String, Object> extras) {
        for (Map.Entry<String, Object> entry : extras.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof Boolean) {
                intent.putExtra(key, (Boolean) value);
            } else if (value instanceof Long) {
                intent.putExtra(key, (Long) value);
            } else if (value instanceof Integer) {
                intent.putExtra(key, (Integer) value);
            } else if (value instanceof String) {
                intent.putExtra(key, (String) value);
            } else if (value instanceof ArrayList) {
                // Only string array lists are part of the contract.
                ArrayList<String> strings = new ArrayList<>();
                for (Object item : (ArrayList<?>) value) {
                    if (item instanceof String) {
                        strings.add((String) item);
                    }
                }
                intent.putExtra(key, strings);
            }
        }
    }
}
