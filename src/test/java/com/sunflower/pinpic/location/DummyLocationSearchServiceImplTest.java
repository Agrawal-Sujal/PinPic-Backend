package com.sunflower.pinpic.location;

import com.sunflower.pinpic.location.dto.LocationSuggestionDto;
import com.sunflower.pinpic.location.service.impl.DummyLocationSearchServiceImpl;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DummyLocationSearchServiceImplTest {

    private final DummyLocationSearchServiceImpl service = new DummyLocationSearchServiceImpl();

    @Test
    void blankQueryReturnsEmptyList() {
        assertTrue(service.searchLocations("", 6).isEmpty());
        assertTrue(service.searchLocations("   ", 6).isEmpty());
        assertTrue(service.searchLocations(null, 6).isEmpty());
    }

    @Test
    void matchesPrefixFirstAndIsCaseInsensitive() {
        List<LocationSuggestionDto> results = service.searchLocations("taj", 6);
        assertFalse(results.isEmpty());
        assertEquals("Taj Mahal", results.get(0).getName());
    }

    @Test
    void respectsLimitAndClampsMaximum() {
        List<LocationSuggestionDto> limited = service.searchLocations("a", 6);
        assertEquals(6, limited.size());

        List<LocationSuggestionDto> clamped = service.searchLocations("a", 50);
        assertEquals(10, clamped.size());
    }

    @Test
    void matchesByCityOrCountry() {
        List<LocationSuggestionDto> mumbaiResults = service.searchLocations("mumbai", 6);
        assertTrue(mumbaiResults.size() >= 3);
        assertEquals("Mumbai", mumbaiResults.get(0).getName());
    }
}
