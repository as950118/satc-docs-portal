package com.docsportal.docs.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.docsportal.docs.persistence.SpecAction;
import com.docsportal.docs.persistence.SpecEvent;
import com.docsportal.docs.persistence.SpecStatus;

class SpecCommentApiTest extends SpecApiTestSupport {

    private String draftPrd() throws Exception {
        return idOf(postJson("/api/v1/specs", login("planner"), "{\"title\":\"P\",\"body\":\"B\"}"));
    }

    private String approvedPrd() throws Exception {
        String id = draftPrd();
        act(id, "approve", login("planner")).andExpect(status().isOk());
        return id;
    }

    private ResultActions act(String id, String action, String bearer) throws Exception {
        return mvc.perform(post("/api/v1/specs/" + id + "/" + action).header("Authorization", bearer));
    }

    private ResultActions comment(String id, String bearer, String body) throws Exception {
        return postJson("/api/v1/specs/" + id + "/comments", bearer, body);
    }

    private List<SpecEvent> comments(String id) {
        return eventsOf(id).stream().filter(e -> e.getAction() == SpecAction.COMMENT).toList();
    }

    @Test
    void prdCommentIsRecordedWithoutMovingStatus() throws Exception {
        String prd = draftPrd();

        comment(prd, login("backend"), "{\"comment\":\"응답 형식이 애매함\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("DRAFT"));

        assertThat(doc(prd).getStatus()).isEqualTo(SpecStatus.DRAFT);
        assertThat(comments(prd)).singleElement().satisfies(e -> {
            assertThat(e.getFromStatus()).isEqualTo(SpecStatus.DRAFT);
            assertThat(e.getToStatus()).isEqualTo(SpecStatus.DRAFT);
            assertThat(e.getComment()).isEqualTo("응답 형식이 애매함");
        });
    }

    @Test
    void sameCommentTwiceIsRecordedTwice() throws Exception {
        String prd = approvedPrd();
        comment(prd, login("planner"), "{\"comment\":\"확인 필요\"}").andExpect(status().isOk());
        comment(prd, login("planner"), "{\"comment\":\"확인 필요\"}").andExpect(status().isOk());
        assertThat(comments(prd)).hasSize(2);
        assertThat(doc(prd).getStatus()).isEqualTo(SpecStatus.PRD_APPROVED);
    }

    @Test
    void techDocCommentIsRecordedWithoutMovingStatus() throws Exception {
        String prd = approvedPrd();
        mvc.perform(put("/api/v1/specs/" + prd + "/tech-areas").header("Authorization", login("planner"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"areas\":[\"BE\"]}")).andExpect(status().isOk());
        String be = idOf(postJson("/api/v1/specs/" + prd + "/tech-docs", login("backend"),
            "{\"area\":\"BE\",\"title\":\"BE 설계\",\"body\":\"본문\"}").andExpect(status().isOk()));
        act(be, "submit", login("backend")).andExpect(status().isOk());

        comment(be, login("frontend"), "{\"comment\":\"FE 에서 필요한 필드가 빠짐\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("IN_REVIEW"));

        assertThat(doc(be).getStatus()).isEqualTo(SpecStatus.IN_REVIEW);
        assertThat(comments(be)).singleElement().satisfies(e -> {
            assertThat(e.getFromStatus()).isEqualTo(SpecStatus.IN_REVIEW);
            assertThat(e.getToStatus()).isEqualTo(SpecStatus.IN_REVIEW);
            assertThat(e.getActorRole()).isEqualTo("FRONTEND");
        });
    }

    @Test
    void blankOrMissingCommentIsBadRequest() throws Exception {
        String prd = draftPrd();
        String planner = login("planner");
        comment(prd, planner, "{\"comment\":\"   \"}").andExpect(status().isBadRequest());
        act(prd, "comments", planner).andExpect(status().isBadRequest());
        assertThat(comments(prd)).isEmpty();
    }

    @Test
    void rolesWithoutSpecParticipationAreForbidden() throws Exception {
        String prd = draftPrd();
        for (String user : List.of("viewer", "admin", "uploader")) {
            comment(prd, login(user), "{\"comment\":\"x\"}").andExpect(status().isForbidden());
        }
        comment(prd, "Bearer nope", "{\"comment\":\"x\"}").andExpect(status().isUnauthorized());
        assertThat(comments(prd)).isEmpty();
    }

    @Test
    void supersededPrdRejectsComments() throws Exception {
        String v1 = approvedPrd();
        String planner = login("planner");
        String v2 = idOf(act(v1, "new-version", planner).andExpect(status().isOk()));
        act(v2, "approve", planner).andExpect(status().isOk());
        assertThat(doc(v1).getStatus()).isEqualTo(SpecStatus.SUPERSEDED);

        comment(v1, planner, "{\"comment\":\"x\"}").andExpect(status().isConflict());
        assertThat(comments(v1)).isEmpty();
    }
}
