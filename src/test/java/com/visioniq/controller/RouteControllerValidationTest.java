package com.visioniq.controller;

import com.visioniq.exception.GlobalExceptionHandler;
import com.visioniq.service.CarrierService;
import com.visioniq.service.CityDataService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RouteControllerValidationTest {

    @Mock
    private CarrierService carrierService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        CityDataService cityDataService = new CityDataService();
        cityDataService.init();
        RouteController controller = new RouteController(carrierService, cityDataService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("Should return 422 AMBIGUOUS_STATE_WARNING and block downstream calls for Bhopal -> Uttarakhand")
    void testStateOnlyDestinationWarning() throws Exception {
        String body = """
                {
                  "origin": "Bhopal",
                  "destination": "Uttarakhand",
                  "cargoType": "Electronics",
                  "priority": "BALANCED",
                  "fragile": false,
                  "perishable": false
                }
                """;

        mockMvc.perform(post("/api/route/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errorType").value("AMBIGUOUS_STATE_WARNING"))
                .andExpect(jsonPath("$.field").value("destination"))
                .andExpect(jsonPath("$.suggestions[0]").exists());

        verifyNoInteractions(carrierService);
    }

    @Test
    @DisplayName("Should return 400 UNKNOWN_LOCATION_ERROR and halt processing for Haridwar -> Abrakadabra")
    void testUnknownDestinationBlocked() throws Exception {
        String body = """
                {
                  "origin": "Haridwar",
                  "destination": "Abrakadabra",
                  "cargoType": "Electronics",
                  "priority": "BALANCED",
                  "fragile": false,
                  "perishable": false
                }
                """;

        mockMvc.perform(post("/api/route/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errorType").value("UNKNOWN_LOCATION_ERROR"))
                .andExpect(jsonPath("$.field").value("destination"));

        verifyNoInteractions(carrierService);
    }

    @Test
    @DisplayName("Should reject malformed numeric city input before downstream execution")
    void testInvalidRegexFormatRejected() throws Exception {
        String body = """
                {
                  "origin": "Delhi@123",
                  "destination": "Mumbai",
                  "cargoType": "Electronics",
                  "priority": "BALANCED",
                  "fragile": false,
                  "perishable": false
                }
                """;

        mockMvc.perform(post("/api/route/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errorType").value("INVALID_FORMAT"))
                .andExpect(jsonPath("$.field").value("origin"));

        verifyNoInteractions(carrierService);
    }

    @Test
    @DisplayName("Should block identical origin and destination hubs")
    void testSameOriginAndDestinationBlocked() throws Exception {
        String body = """
                {
                  "origin": "Bhopal",
                  "destination": "462001",
                  "cargoType": "Electronics",
                  "priority": "BALANCED",
                  "fragile": false,
                  "perishable": false
                }
                """;

        mockMvc.perform(post("/api/route/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errorType").value("SAME_ORIGIN_DESTINATION"));

        verifyNoInteractions(carrierService);
    }

    @Test
    @DisplayName("Should resolve valid city names to PIN codes and proceed cleanly")
    void testValidCityNamesResolveAndInvokeService() throws Exception {
        when(carrierService.getRankedCarriers(eq("249401"), eq("110001"), anyString(), anyString(), anyBoolean(), anyBoolean()))
                .thenReturn(List.of());

        String body = """
                {
                  "origin": "Haridwar",
                  "destination": "Delhi",
                  "cargoType": "Electronics",
                  "priority": "FASTEST",
                  "fragile": false,
                  "perishable": false
                }
                """;

        mockMvc.perform(post("/api/route/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.origin").value("249401"))
                .andExpect(jsonPath("$.originCity").value("Haridwar"))
                .andExpect(jsonPath("$.destination").value("110001"))
                .andExpect(jsonPath("$.destinationCity").value("Delhi"));

        verify(carrierService).getRankedCarriers("249401", "110001", "Electronics", "FASTEST", false, false);
    }
}
