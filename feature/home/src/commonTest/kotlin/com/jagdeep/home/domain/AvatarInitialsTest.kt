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
    }

    @Test fun names_without_matching_initials_stay_whole() {
        assertEquals("Jagdeep Naik", withoutAvatarInitials("Jagdeep Naik"))
        assertEquals("AB Smith", withoutAvatarInitials("AB Smith"))
        assertEquals("JN", withoutAvatarInitials("JN"))
        assertEquals("Ravi Kumar", withoutAvatarInitials("Ravi Kumar"))
    }
}
