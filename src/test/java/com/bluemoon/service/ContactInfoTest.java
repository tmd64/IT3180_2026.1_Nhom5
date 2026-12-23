package com.bluemoon.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ContactInfoTest {
    @Test
    void normalizesGmailAddressForLogin() {
        assertEquals("user@gmail.com", ContactInfo.normalizeEmail("  User@GMAIL.com "));
    }

    @Test
    void normalizesVietnamesePhoneWithCountryCode() {
        assertEquals("0903123401", ContactInfo.normalizePhone("+84 903 123 401"));
    }

    @Test
    void normalizesDirectoryMobileLandlineAndExtension() {
        assertEquals("0903123401", ContactInfo.normalizeDirectoryPhone("+84 903 123 401"));
        assertEquals("02438251234", ContactInfo.normalizeDirectoryPhone("(024) 3825-1234"));
        assertEquals("02438251234 ext 12", ContactInfo.normalizeDirectoryPhone("024 3825 1234 ext. 12"));
        assertEquals("02438251234 ext 8", ContactInfo.normalizeDirectoryPhone("02438251234x8"));
    }

    @Test
    void rejectsLettersAndOverlongDirectoryPhone() {
        for (String invalid : new String[]{"abc", "0123", "0243825123456", "02438251234 ext 1234567"}) {
            assertThrows(IllegalArgumentException.class, () -> ContactInfo.normalizeDirectoryPhone(invalid), invalid);
        }
        var apartment = new com.bluemoon.model.Domain.Apartment(null, "Z901", "HK-Z901",
                java.math.BigDecimal.TEN, "Hộ An", "abc", java.time.LocalDate.now(),
                com.bluemoon.model.Domain.OccupancyStatus.OCCUPIED, true);
        var admin = new com.bluemoon.model.Domain.AppUser(1, "admin", "Quản trị",
                com.bluemoon.model.Domain.Role.ADMIN);
        var error = assertThrows(IllegalArgumentException.class,
                () -> new ApartmentService(null).save(admin, apartment));
        org.junit.jupiter.api.Assertions.assertTrue(error.getMessage().contains("Số điện thoại"));
    }

    @Test
    void requiresAtLeastOneContactForAccount() {
        assertThrows(IllegalArgumentException.class, () -> ContactInfo.normalizeContacts("", ""));
    }

    @Test
    void preservesInternalUsernameForLogin() {
        assertEquals("admin", ContactInfo.normalizeLoginIdentifier("  ADMIN  "));
    }
}
