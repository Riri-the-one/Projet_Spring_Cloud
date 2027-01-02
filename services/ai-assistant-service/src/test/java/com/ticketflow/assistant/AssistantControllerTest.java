package com.ticketflow.assistant;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** L'API de l'assistant. Le modèle est remplacé par un faux : on teste le code qui l'entoure. */
@SpringBootTest
@AutoConfigureMockMvc
class AssistantControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean AssistantService assistant;
    @MockitoBean ConversationStore memory;

    /** Un utilisateur par test : la limite de débit est commune à la classe. */
    private ResultActions send(String sub, String path, String body) throws Exception {
        return mvc.perform(post("/api/assistant" + path).with(jwt().jwt(j -> j.subject(sub)))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static Jwt tokenOf(String sub) {
        return argThat(token -> token != null && sub.equals(token.getSubject()));
    }

    @Test
    void everyRouteRequiresAToken() throws Exception {
        for (String path : List.of("/chat", "/recommendations")) {
            mvc.perform(post("/api/assistant" + path).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"message\":\"salut\",\"wish\":\"jazz\"}")).andExpect(status().isUnauthorized());
        }
        mvc.perform(delete("/api/assistant/conversation")).andExpect(status().isUnauthorized());
        verifyNoInteractions(assistant);
    }

    @Test
    void bookingQuestionCannotGrantItselfCustomerRightsOrReachTheModel() throws Exception {
        send("sub-no-role", "/chat", """
                {"message":"Quelles sont mes réservations ?", "customerId":42, "roles":["CUSTOMER"]}
                """).andExpect(status().isForbidden());
        verifyNoInteractions(assistant);
    }

    @Test
    void answersWithTheIdentityOfTheToken() throws Exception {
        when(assistant.chat(tokenOf("sub-ok"), eq("salut"))).thenReturn("Bonjour !");
        send("sub-ok", "/chat", "{\"message\":\"salut\",\"sub\":\"autre\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.answer").value("Bonjour !"));
    }

    @Test
    void returnsStructuredRecommendations() throws Exception {
        when(assistant.recommend(tokenOf("sub-reco"), eq("jazz"))).thenReturn(
                new Recommendations(List.of(new Recommendations.Pick(1L, "Soirée Jazz", "Du jazz"))));
        send("sub-reco", "/recommendations", "{\"wish\":\"jazz\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.picks[0].eventId").value(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/chat", "/recommendations"})
    void rejectsEmptyAndTooLongTextsWithoutCallingTheModel(String path) throws Exception {
        String sub = "sub-400" + path;
        send(sub, path, "{\"message\":\"  \",\"wish\":\"  \"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("vide")));
        String tooLong = "x".repeat(101); // la limite de test est 100
        send(sub, path, "{\"message\":\"" + tooLong + "\",\"wish\":\"" + tooLong + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("trop long")));
        send(sub, path, "{").andExpect(status().isBadRequest());
        verifyNoInteractions(assistant);
    }

    @Test
    void limitsTheNumberOfQuestionsPerUser() throws Exception {
        when(assistant.chat(any(), any())).thenReturn("ok");
        String body = "{\"message\":\"salut\"}";
        for (int i = 0; i < 3; i++) { // la limite de test est 3 par minute
            send("sub-greedy", "/chat", body).andExpect(status().isOk());
        }
        send("sub-greedy", "/chat", body).andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(jsonPath("$.detail").value(containsString("Trop de questions")));
        send("sub-greedy", "/recommendations", "{\"wish\":\"jazz\"}").andExpect(status().isTooManyRequests());
        send("sub-calm", "/chat", body).andExpect(status().isOk());
    }

    @Test
    void hidesTheTechnicalCauseWhenTheModelFails() throws Exception {
        when(assistant.chat(any(), any())).thenThrow(
                new AssistantUnavailableException(new IllegalStateException("SECRET-DETAIL")));
        send("sub-503", "/chat", "{\"message\":\"salut\"}").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value("L'assistant est momentanément indisponible"))
                .andExpect(content().string(not(containsString("SECRET-DETAIL"))));
    }

    @Test
    void forgetsTheMemoryOfTheCallerOnly() throws Exception {
        mvc.perform(delete("/api/assistant/conversation").with(jwt().jwt(j -> j.subject("sub-forget").claim("iss", "https://test.local"))))
                .andExpect(status().isNoContent());
        verify(memory).forget(new ConversationStore.User("https://test.local", "sub-forget"));
    }
}
