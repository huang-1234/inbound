package com.workbuddy.inbound;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SwaggerCheckTest {
    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> "jdbc:h2:mem:swagger_check;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE");
    }
    @Autowired MockMvc mockMvc;

    @Test
    void apiDocsContainsHotelDetailAndAlbumPaths() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/hotels/{hotelId}/detail']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/hotels/{hotelId}/album']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/hotels/{hotelId}/detail'].get.summary").value("酒店详情"))
                .andExpect(jsonPath("$.paths['/api/v1/hotels/{hotelId}/album'].get.summary").value("酒店相册"));
    }
}
