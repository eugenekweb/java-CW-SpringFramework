package com.example.hotel.controller;

import com.example.hotel.entity.Hotel;
import com.example.hotel.repository.HotelRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.cloud.discovery.enabled=false")
@AutoConfigureMockMvc
@Transactional
class HotelControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private HotelRepository hotelRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        hotelRepository.deleteAll();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void createHotel_asAdmin_shouldSucceed() throws Exception {
        Hotel hotel = new Hotel(null, "Test Hotel", "Test Address");

        mockMvc.perform(post("/v1/api/hotels")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(hotel)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name", is("Test Hotel")))
                .andExpect(jsonPath("$.address", is("Test Address")))
                .andExpect(jsonPath("$.id", notNullValue()));
    }

    @Test
    @WithMockUser(roles = "USER")
    void createHotel_asUser_shouldFail() throws Exception {
        Hotel hotel = new Hotel(null, "Test Hotel", "Test Address");

        mockMvc.perform(post("/v1/api/hotels")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(hotel)))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "USER")
    void getAllHotels_asUser_shouldSucceed() throws Exception {
        hotelRepository.save(new Hotel(null, "Hotel 1", "Address 1"));
        hotelRepository.save(new Hotel(null, "Hotel 2", "Address 2"));

        mockMvc.perform(get("/v1/api/hotels"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].name", is("Hotel 1")))
                .andExpect(jsonPath("$[1].name", is("Hotel 2")));
    }

    @Test
    void getAllHotels_unauthenticated_shouldFail() throws Exception {
        mockMvc.perform(get("/v1/api/hotels"))
                .andExpect(status().isForbidden()); // 403 для неавторизованных пользователей (стандартное поведение
                                                    // Spring Security)
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void deleteHotel_asAdmin_shouldSucceed() throws Exception {
        Hotel saved = hotelRepository.save(new Hotel(null, "Hotel to Delete", "Address"));

        mockMvc.perform(delete("/v1/api/hotels/" + saved.getId()))
                .andExpect(status().isNoContent());
    }

    @Test
    @WithMockUser(roles = "USER")
    void deleteHotel_asUser_shouldFail() throws Exception {
        Hotel saved = hotelRepository.save(new Hotel(null, "Hotel to Delete", "Address"));

        mockMvc.perform(delete("/v1/api/hotels/" + saved.getId()))
                .andExpect(status().isForbidden());
    }
}
