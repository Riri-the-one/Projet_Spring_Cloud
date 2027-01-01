package com.ticketflow.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** Le module démarre, Spring AI est branché et la sécurité de base tient, sans appeler de modèle. */
@SpringBootTest
@AutoConfigureMockMvc
class AiAssistantServiceApplicationTest {
    @Autowired MockMvc mvc;
    @Autowired ChatClient.Builder chatClient;

    @Test
    void springAiProvidesAChatClient() {
        assertThat(chatClient.build()).isNotNull();
    }

    @Test
    void healthIsPublicAndTheRestRequiresAToken() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(post("/api/assistant/chat")).andExpect(status().isUnauthorized());
    }

    @Test
    void undeclaredRoutesAreRefusedEvenWithAToken() throws Exception {
        mvc.perform(get("/api/other").with(jwt())).andExpect(status().isForbidden());
    }
}
