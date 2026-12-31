package com.sunflower.pinpic.location.service.impl;

import com.sunflower.pinpic.common.exception.ExternalServiceException;
import com.sunflower.pinpic.location.dto.LocationSuggestionDto;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class PhotonLocationSearchServiceImplTest {

    private PhotonLocationSearchServiceImpl createServiceWithServer(MockRestServiceServer[] serverHolder) {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://photon.komoot.io");
        serverHolder[0] = MockRestServiceServer.bindTo(builder).build();
        return new PhotonLocationSearchServiceImpl(builder.build());
    }

    @Test
    void blankQueryReturnsEmptyWithoutCallingApi() {
        MockRestServiceServer[] serverHolder = new MockRestServiceServer[1];
        PhotonLocationSearchServiceImpl service = createServiceWithServer(serverHolder);

        assertTrue(service.searchLocations("", 6).isEmpty());
        assertTrue(service.searchLocations("   ", 6).isEmpty());
        assertTrue(service.searchLocations(null, 6).isEmpty());
        serverHolder[0].verify();
    }

    @Test
    void parsesPhotonGeoJsonAndSwapsCoordinateOrder() {
        MockRestServiceServer[] serverHolder = new MockRestServiceServer[1];
        PhotonLocationSearchServiceImpl service = createServiceWithServer(serverHolder);

        String photonJson = """
                {
                  "type": "FeatureCollection",
                  "features": [
                    {
                      "type": "Feature",
                      "properties": {
                        "osm_type": "W",
                        "osm_id": 375257537,
                        "type": "house",
                        "name": "Taj Mahal",
                        "district": "Taj Ganj",
                        "city": "Agra",
                        "state": "Uttar Pradesh",
                        "country": "India"
                      },
                      "geometry": {
                        "type": "Point",
                        "coordinates": [78.0421013, 27.1750075]
                      }
                    }
                  ]
                }
                """;

        serverHolder[0].expect(requestTo("https://photon.komoot.io/api/?q=Taj%20Mahal&limit=6"))
                .andRespond(withSuccess(photonJson, MediaType.APPLICATION_JSON));

        List<LocationSuggestionDto> results = service.searchLocations("Taj Mahal", 6);
        assertEquals(1, results.size());

        LocationSuggestionDto first = results.get(0);
        assertEquals("W-375257537", first.getId());
        assertEquals("Taj Mahal", first.getName());
        assertEquals("Taj Mahal, Taj Ganj, Agra, Uttar Pradesh, India", first.getDisplayName());
        assertEquals(27.1750075, first.getLatitude());
        assertEquals(78.0421013, first.getLongitude());
        assertEquals("Agra", first.getCity());
        assertEquals("Uttar Pradesh", first.getState());
        assertEquals("India", first.getCountry());
        assertEquals("house", first.getType());

        serverHolder[0].verify();
    }

    @Test
    void clampsLimitAndSkipsInvalidFeatures() {
        MockRestServiceServer[] serverHolder = new MockRestServiceServer[1];
        PhotonLocationSearchServiceImpl service = createServiceWithServer(serverHolder);

        String photonJson = """
                {
                  "type": "FeatureCollection",
                  "features": [
                    {
                      "type": "Feature",
                      "properties": { "name": "Missing Coords" },
                      "geometry": { "type": "Point", "coordinates": [] }
                    },
                    {
                      "type": "Feature",
                      "properties": {
                        "osm_type": "R",
                        "osm_id": 123,
                        "name": "Paris",
                        "city": "Paris",
                        "country": "France"
                      },
                      "geometry": { "type": "Point", "coordinates": [2.3522, 48.8566] }
                    }
                  ]
                }
                """;

        serverHolder[0].expect(requestTo("https://photon.komoot.io/api/?q=Paris&limit=10"))
                .andRespond(withSuccess(photonJson, MediaType.APPLICATION_JSON));

        List<LocationSuggestionDto> results = service.searchLocations("Paris", 50);
        assertEquals(1, results.size());
        assertEquals("Paris, France", results.get(0).getDisplayName());
        serverHolder[0].verify();
    }

    @Test
    void throwsCleanExceptionWhenPhotonFails() {
        MockRestServiceServer[] serverHolder = new MockRestServiceServer[1];
        PhotonLocationSearchServiceImpl service = createServiceWithServer(serverHolder);

        serverHolder[0].expect(requestTo("https://photon.komoot.io/api/?q=Mumbai&limit=6"))
                .andRespond(withServerError());

        assertThrows(ExternalServiceException.class, () -> service.searchLocations("Mumbai", 6));
        serverHolder[0].verify();
    }
}
