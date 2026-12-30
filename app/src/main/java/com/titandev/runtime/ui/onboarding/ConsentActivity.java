package com.titandev.runtime.ui.onboarding;

import android.content.Intent;
import android.os.Bundle;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.titandev.runtime.MainActivity;
import com.titandev.runtime.R;
import com.titandev.runtime.data.local.AppPreferences;
import com.titandev.runtime.databinding.ActivityConsentLocalDataBinding;
import com.titandev.runtime.ui.privacy.PrivacyPolicyActivity;
import com.titandev.runtime.ui.privacy.TermsActivity;

/**
 * Standalone Privacy &amp; Terms consent screen (step 5 of the first-run flow). The checkbox must
 * be explicitly checked before "Agree &amp; open RunTime" can continue. Consent and first-run
 * completion are stored only in local SharedPreferences; no account or network call is involved.
 */
public class ConsentActivity extends AppCompatActivity {

    private ActivityConsentLocalDataBinding binding;
    private AppPreferences prefs;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityConsentLocalDataBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        prefs = new AppPreferences(this);

        applyWindowInsets();

        binding.topBar.tvHeaderTitle.setText(R.string.consent_title);
        binding.topBar.btnBack.setContentDescription(getString(R.string.consent_back_to_welcome));
        binding.topBar.btnBack.setOnClickListener(v -> finish());

        binding.rowPrivacyPolicy.setOnClickListener(v ->
                startActivity(new Intent(this, PrivacyPolicyActivity.class)));
        binding.rowTermsConditions.setOnClickListener(v ->
                startActivity(new Intent(this, TermsActivity.class)));

        binding.rowConsentCheck.setOnClickListener(v -> binding.cbConsent.toggle());
        binding.cbConsent.setChecked(false);
        binding.cbConsent.setOnCheckedChangeListener((buttonView, isChecked) ->
                updateContinueState(isChecked));
        binding.btnConsentContinue.setOnClickListener(v -> {
            if (!binding.cbConsent.isChecked()) {
                return;
            }
            prefs.setOnboardingAndConsentComplete();
            Intent intent = new Intent(this, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
        });
        updateContinueState(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (binding != null) {
            updateContinueState(binding.cbConsent.isChecked());
        }
    }

    private void applyWindowInsets() {
        final int base = getResources().getDimensionPixelSize(R.dimen.rt_screen_gutter);
        ViewCompat.setOnApplyWindowInsetsListener(binding.consentRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(
                    base + systemBars.left,
                    base + systemBars.top,
                    base + systemBars.right,
                    base + systemBars.bottom);
            return insets;
        });
    }

    private void updateContinueState(boolean accepted) {
        binding.btnConsentContinue.setEnabled(accepted);
        binding.tvConsentHint.setText(accepted
                ? R.string.consent_hint_ready
                : R.string.consent_hint_accept);
        binding.rowConsentCheck.setContentDescription(getString(
                R.string.consent_checkbox));
        ViewCompat.setStateDescription(binding.rowConsentCheck, getString(accepted
                ? R.string.consent_checkbox_state_on
                : R.string.consent_checkbox_state_off));
        binding.rowConsentCheck.setSelected(accepted);
    }
}
