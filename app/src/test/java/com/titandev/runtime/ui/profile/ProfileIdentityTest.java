package com.titandev.runtime.ui.profile;

import com.titandev.runtime.domain.ProfileIdentity;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ProfileIdentityTest {

    @Test
    public void blankInputResolvesToNeutralDefaultName() {
        assertEquals("Your RunTime", ProfileIdentity.normalizeDisplayName(null));
        assertEquals("Your RunTime", ProfileIdentity.normalizeDisplayName(""));
        assertEquals("Your RunTime", ProfileIdentity.normalizeDisplayName("   \t\n "));
        assertTrue(ProfileIdentity.isDefaultDisplayName("  "));
        assertTrue(ProfileIdentity.isDefaultDisplayName("  Your   RunTime "));
    }

    @Test
    public void displayNameIsTrimmedCollapsedAndCapped() {
        assertEquals("Asha Menon", ProfileIdentity.normalizeDisplayName("  Asha   Menon  "));
        assertFalse(ProfileIdentity.isDefaultDisplayName("Asha Menon"));

        String tooLong = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
        String normalized = ProfileIdentity.normalizeDisplayName(tooLong);
        assertEquals(ProfileIdentity.MAX_DISPLAY_NAME_LENGTH, normalized.length());
        assertEquals("abcdefghijklmnopqrstuvwxyzABCDEF", normalized);

        String exact = "12345678901234567890123456789012";
        assertEquals(exact, ProfileIdentity.normalizeDisplayName(exact));
    }

    @Test
    public void initialsFollowDesignRules() {
        assertEquals("YR", ProfileIdentity.getInitials(null));
        assertEquals("YR", ProfileIdentity.getInitials("   "));
        assertEquals("YR", ProfileIdentity.getInitials("Your RunTime"));
        assertEquals("YR", ProfileIdentity.getInitials("your runtime"));
        assertEquals("A", ProfileIdentity.getInitials("A"));
        assertEquals("AL", ProfileIdentity.getInitials("Alice"));
        assertEquals("AB", ProfileIdentity.getInitials("Alice Bob"));
        assertEquals("MW", ProfileIdentity.getInitials("mary jane watson"));
        assertEquals("AB", ProfileIdentity.getInitials("  alice   bob  "));
        assertEquals("VG", ProfileIdentity.getInitials("Vincent van Gogh"));
    }

    @Test
    public void longNamesKeepValidLocalInitials() {
        String singleLongWord = "Supercalifragilisticexpialidocious";
        assertEquals("SU", ProfileIdentity.getInitials(singleLongWord));

        assertEquals("AW", ProfileIdentity.getInitials("Alexandria Wellington"));
        // Names longer than the approved cap resolve to the truncated local name first.
        assertEquals("AM", ProfileIdentity.getInitials(
                "Alexandria Catherine Montgomery Wellington"));

        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < 80; i++) {
            builder.append('x');
        }
        String capped = ProfileIdentity.normalizeDisplayName(builder.toString());
        assertEquals(ProfileIdentity.MAX_DISPLAY_NAME_LENGTH, capped.length());
        assertEquals("XX", ProfileIdentity.getInitials(builder.toString()));
    }
}
