package com.titandev.runtime.ui.corridor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModel;

/**
 * Configuration-change retained state holder for {@link AddCorridorActivity}.
 *
 * <p>Keeps the full unsaved draft (including fetched corridor geometry) alive across rotation
 * without touching Room. Process recreation falls back to the Activity's minimal saved-state JSON
 * and/or reloads a durable saved route from Room.</p>
 */
public final class AddCorridorViewModel extends ViewModel {

    public interface Listener {
        void onEditorStateChanged();
    }

    private CorridorEditorState editorState = new CorridorEditorState();
    @Nullable
    private Listener listener;

    @NonNull
    public CorridorEditorState getEditorState() {
        return editorState;
    }

    public void replaceEditorState(@NonNull CorridorEditorState replacement) {
        editorState = replacement;
    }

    public boolean isInitialized() {
        return editorState.initialized;
    }

    public void setListener(@Nullable Listener newListener) {
        listener = newListener;
    }

    public void clearListener(@Nullable Listener expected) {
        if (listener == expected) {
            listener = null;
        }
    }

    public void notifyStateChanged() {
        Listener current = listener;
        if (current != null) {
            current.onEditorStateChanged();
        }
    }
}
