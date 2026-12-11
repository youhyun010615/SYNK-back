package com.synk.controller;

import com.synk.global.exception.GlobalExceptionHandler;
import com.synk.service.RoomService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 방 생성·설정 수정 요청이 실제 컨트롤러에서 검증되는지 확인한다. */
class RoomSettingsValidationTest {

    private RoomService roomService;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        roomService = mock(RoomService.class);
        mvc = MockMvcBuilders.standaloneSetup(new RoomController(roomService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private void expectUpdateRejected(String json) throws Exception {
        mvc.perform(patch("/api/rooms/1").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest());
    }

    private void expectUpdateAccepted(String json) throws Exception {
        mvc.perform(patch("/api/rooms/1").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk());
    }

    private static String createJson(String name, int maxMembers, int count) {
        return """
                {"name":"%s","maxMembers":%d,"dailyMissionCount":%d,
                 "missionStartTime":"10:00","missionEndTime":"22:00"}
                """.formatted(name, maxMembers, count);
    }

    @Test
    void 설정_수정의_잘못된_값은_서비스에_가기_전에_거절한다() throws Exception {
        expectUpdateRejected("{\"name\":\"\"}");
        expectUpdateRejected("{\"name\":\"   \"}");
        expectUpdateRejected("{\"name\":\"" + "가".repeat(31) + "\"}");
        expectUpdateRejected("{\"dailyMissionCount\":0}");
        expectUpdateRejected("{\"dailyMissionCount\":11}");
        expectUpdateRejected("{\"maxMembers\":0}");
        expectUpdateRejected("{\"maxMembers\":11}");
        expectUpdateRejected("{\"thumbnail\":\"javascript:alert(1)\"}");

        verifyNoInteractions(roomService);
    }

    @Test
    void 프론트가_보내는_형태의_수정_요청은_통과한다() throws Exception {
        expectUpdateAccepted("""
                {"name":"우리방","dailyMissionCount":5,"missionStartTime":"09:00","missionEndTime":"24:00"}
                """);
        expectUpdateAccepted("{\"thumbnail\":\"https://example.com/t.jpg\"}");
        expectUpdateAccepted("{}");
    }

    @Test
    void 방_생성도_상한을_검증한다() throws Exception {
        for (String json : new String[]{
                createJson("방", 11, 3), createJson("방", 5, 11), createJson("가".repeat(31), 5, 3)}) {
            mvc.perform(post("/api/rooms").contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(roomService);

        mvc.perform(post("/api/rooms").contentType(MediaType.APPLICATION_JSON).content(createJson("방", 10, 5)))
                .andExpect(status().isOk());
    }
}
