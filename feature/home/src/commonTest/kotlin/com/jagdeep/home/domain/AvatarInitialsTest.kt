package com.jagdeep.home.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class AvatarInitialsTest {
    @Test fun the_avatar_initials_are_dropped_and_the_name_kept() {
        assertEquals("Jagdeep Naik", withoutAvatarInitials("JN Jagdeep Naik"))
        assertEquals("Jagdeep Naik", withoutAvatarInitials("J Jagdeep Naik"))
        assertEquals("Jagdeep Naik", withoutAvatarInitials("Jagdeep Naik JN"))
        assertEquals("Jagdeep Kumar Naik", withoutAvatarInitials(" JKN  Jagdeep Kumar Naik "))
        assertEquals("Jagdeep", withoutAvatarInitials("J Jagdeep"))
        // Owner report, 4 December 2026: the first two words' letters, and the first word's first two letters.
        assertEquals("Syed Hussain Askar", withoutAvatarInitials("SH Syed Hussain Askar"))
        assertEquals("Syed Hussain Askar", withoutAvatarInitials("SA Syed Hussain Askar"))
        assertEquals("Syed Hussain Askar", withoutAvatarInitials("SY Syed Hussain Askar"))
        assertEquals("Sasikumar Boopalan", withoutAvatarInitials("SB Sasikumar Boopalan"))
    }

    @Test fun profiles_saved_with_the_avatar_letters_still_match_and_show_the_name_only() {
        assertEquals("Syed Hussain Askar", shownSmyName("SH Syed Hussain Askar"))
        assertEquals(true, sameSmyPerson("SH Syed Hussain Askar", "Syed Hussain Askar"))
        assertEquals(true, sameSmyPerson("sasikumar boopalan", "SB Sasikumar Boopalan"))
        assertEquals(false, sameSmyPerson("SH Syed Hussain Askar", "Sasikumar Boopalan"))
    }

    @Test fun names_without_matching_initials_stay_whole() {
        assertEquals("Jagdeep Naik", withoutAvatarInitials("Jagdeep Naik"))
        assertEquals("AB Smith", withoutAvatarInitials("AB Smith"))
        assertEquals("JN", withoutAvatarInitials("JN"))
        assertEquals("Ravi Kumar", withoutAvatarInitials("Ravi Kumar"))
        assertEquals("HS Syed", withoutAvatarInitials("HS Syed"), "Letters out of order")
    }
}
