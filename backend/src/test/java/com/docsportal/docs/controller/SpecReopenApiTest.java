package com.docsportal.docs.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.docsportal.docs.persistence.SpecAction;
import com.docsportal.docs.persistence.SpecEvent;
import com.docsportal.docs.persistence.SpecStatus;
import com.jayway.jsonpath.JsonPath;

class SpecReopenApiTest extends SpecApiTestSupport {

    private static final String PR = "https://github.com/as950118/satc-docs-portal/pull/9";
    private static final String REASON = "{\"comment\":\"구현해 보니 응답 구조가 맞지 않음\"}";

    private ResultActions act(String id, String action, String bearer) throws Exception {
        return mvc.perform(post("/api/v1/specs/" + id + "/" + action).header("Authorization", bearer));
    }

    private ResultActions reopen(String id, String bearer, String body) throws Exception {
        return postJson("/api/v1/specs/" + id + "/reopen", bearer, body);
    }

    private ResultActions ackSibling(String id, String bearer) throws Exception {
        return mvc.perform(post("/api/v1/specs/" + id + "/acknowledge-sibling-change").header("Authorization", bearer));
    }

    private String prdWithAreas(String areasJson) throws Exception {
        String planner = login("planner");
        String prd = idOf(postJson("/api/v1/specs", planner, "{\"title\":\"P\",\"body\":\"B\"}"));
        act(prd, "approve", planner).andExpect(status().isOk());
        mvc.perform(put("/api/v1/specs/" + prd + "/tech-areas").header("Authorization", planner)
            .contentType(MediaType.APPLICATION_JSON).content("{\"areas\":" + areasJson + "}")).andExpect(status().isOk());
        return prd;
    }

    private String draftTech(String prd, String area, String user) throws Exception {
        return idOf(postJson("/api/v1/specs/" + prd + "/tech-docs", login(user),
            "{\"area\":\"" + area + "\",\"title\":\"t\",\"body\":\"b\"}").andExpect(status().isOk()));
    }

    private String approvedTech(String prd, String area, String user) throws Exception {
        String id = draftTech(prd, area, user);
        act(id, "submit", login(user)).andExpect(status().isOk());
        act(id, "approve", login(user)).andExpect(status().isOk());
        return id;
    }

    private void toInImplementation(String id, String user) throws Exception {
        act(id, "start-implementation", login(user)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("IN_IMPLEMENTATION"));
    }

    private void toImplReview(String id, String user) throws Exception {
        String bearer = login(user);
        toInImplementation(id, user);
        postJson("/api/v1/specs/" + id + "/pr-links", bearer, "{\"url\":\"" + PR + "/" + id + "\"}").andExpect(status().isOk());
        act(id, "submit-implementation", bearer).andExpect(status().isOk());
    }

    private void toImplemented(String id, String user) throws Exception {
        toImplReview(id, user);
        act(id, "approve-implementation", login("reviewer")).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("IMPLEMENTED"));
    }

    private String detailJson(String id) throws Exception {
        return mvc.perform(get("/api/v1/specs/" + id).header("Authorization", login("viewer")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private List<Map<String, Object>> prLinksOf(String id) throws Exception {
        return JsonPath.read(detailJson(id), "$.data.prLinks");
    }

    private List<SpecEvent> eventsOf(String id, SpecAction action) {
        return eventsOf(id).stream().filter(e -> e.getAction() == action).toList();
    }

    @Test
    void areaRoleReopensDocInImplementation() throws Exception {
        String prd = prdWithAreas("[\"BE\"]");
        String be = approvedTech(prd, "BE", "backend");
        toInImplementation(be, "backend");

        reopen(be, login("backend"), REASON).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("DRAFT"));

        assertThat(doc(be).getStatus()).isEqualTo(SpecStatus.DRAFT);
        assertThat(eventsOf(be, SpecAction.REOPEN)).singleElement().satisfies(e -> {
            assertThat(e.getFromStatus()).isEqualTo(SpecStatus.IN_IMPLEMENTATION);
            assertThat(e.getToStatus()).isEqualTo(SpecStatus.DRAFT);
            assertThat(e.getComment()).isEqualTo("구현해 보니 응답 구조가 맞지 않음");
            assertThat(e.getActor()).isEqualTo("backend");
            assertThat(e.getActorRole()).isEqualTo("BACKEND");
        });
    }

    @Test
    void reviewerReopensDocInImplementationReview() throws Exception {
        String prd = prdWithAreas("[\"BE\"]");
        String be = approvedTech(prd, "BE", "backend");
        toImplReview(be, "backend");

        reopen(be, login("reviewer"), REASON).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("DRAFT"));

        assertThat(eventsOf(be, SpecAction.REOPEN)).singleElement().satisfies(e -> {
            assertThat(e.getFromStatus()).isEqualTo(SpecStatus.IMPL_IN_REVIEW);
            assertThat(e.getActorRole()).isEqualTo("REVIEWER");
        });
    }

    @Test
    void reopenRejectsBlankReasonWrongRoleAndEveryOtherState() throws Exception {
        String prd = prdWithAreas("[\"BE\",\"FE\"]");
        String be = draftTech(prd, "BE", "backend");
        String backend = login("backend");
        String planner = login("planner");

        // 아직 구현 전인 모든 상태는 표에 행이 없어 409 다
        reopen(be, backend, REASON).andExpect(status().isConflict());
        act(be, "submit", backend).andExpect(status().isOk());
        reopen(be, backend, REASON).andExpect(status().isConflict());
        act(be, "request-changes", backend).andExpect(status().isBadRequest());
        postJson("/api/v1/specs/" + be + "/request-changes", backend, "{\"comment\":\"수정\"}").andExpect(status().isOk());
        reopen(be, backend, REASON).andExpect(status().isConflict());
        mvc.perform(put("/api/v1/specs/" + be).header("Authorization", backend)
            .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"b2\"}")).andExpect(status().isOk());
        act(be, "submit", backend).andExpect(status().isOk());
        act(be, "approve", backend).andExpect(status().isOk());
        reopen(be, backend, REASON).andExpect(status().isConflict());

        String fe = approvedTech(prd, "FE", "frontend");
        toImplemented(fe, "frontend");
        reopen(fe, login("frontend"), REASON).andExpect(status().isConflict());
        reopen(fe, login("reviewer"), REASON).andExpect(status().isConflict());

        toInImplementation(be, "backend");
        long beEvents = eventsOf(be).size();
        reopen(be, backend, "{\"comment\":\"   \"}").andExpect(status().isBadRequest());
        act(be, "reopen", backend).andExpect(status().isBadRequest());
        reopen(be, login("frontend"), REASON).andExpect(status().isForbidden());
        reopen(be, planner, REASON).andExpect(status().isForbidden());
        reopen(be, login("viewer"), REASON).andExpect(status().isForbidden());
        reopen(be, "Bearer nope", REASON).andExpect(status().isUnauthorized());
        assertThat(eventsOf(be)).hasSize((int) beEvents);
        assertThat(doc(be).getStatus()).isEqualTo(SpecStatus.IN_IMPLEMENTATION);

        // 이미 DRAFT 인 문서에 다시 열기를 반복하면 새 사유를 삼키지 않고 409
        reopen(be, backend, REASON).andExpect(status().isOk());
        long afterReopen = eventsOf(be).size();
        reopen(be, backend, REASON).andExpect(status().isConflict());
        assertThat(eventsOf(be)).hasSize((int) afterReopen);
        assertThat(eventsOf(be, SpecAction.REOPEN)).hasSize(1);
    }

    @Test
    void reopenedDocGoesThroughReviewAndStartsImplementationAgainKeepingPrLinks() throws Exception {
        String prd = prdWithAreas("[\"BE\"]");
        String be = approvedTech(prd, "BE", "backend");
        String backend = login("backend");
        toImplReview(be, "backend");
        List<Map<String, Object>> linksBefore = prLinksOf(be);
        assertThat(linksBefore).hasSize(1);

        reopen(be, login("reviewer"), REASON).andExpect(status().isOk());
        assertThat(prLinksOf(be)).isEqualTo(linksBefore);
        act(be, "submit-implementation", backend).andExpect(status().isConflict());

        mvc.perform(put("/api/v1/specs/" + be).header("Authorization", backend)
            .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"고친 설계\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("DRAFT"));
        assertThat(prLinksOf(be)).isEqualTo(linksBefore);
        act(be, "submit", backend).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("IN_REVIEW"));
        act(be, "approve", backend).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("APPROVED"));
        assertThat(prLinksOf(be)).isEqualTo(linksBefore);
        act(be, "start-implementation", backend).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("IN_IMPLEMENTATION"));
        assertThat(prLinksOf(be)).isEqualTo(linksBefore);
        // 연결된 PR 이 남아 있으므로 바로 다시 구현 제출할 수 있다
        act(be, "submit-implementation", backend).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("IMPL_IN_REVIEW"));
    }

    @Test
    void reopenNeverMovesPrdDownOrToImplemented() throws Exception {
        String prd = prdWithAreas("[\"BE\",\"FE\"]");
        String be = approvedTech(prd, "BE", "backend");
        String fe = approvedTech(prd, "FE", "frontend");
        assertThat(doc(prd).getStatus()).isEqualTo(SpecStatus.SPEC_APPROVED);
        toImplemented(fe, "frontend");
        toInImplementation(be, "backend");

        reopen(be, login("backend"), REASON).andExpect(status().isOk());

        assertThat(doc(prd).getStatus()).isEqualTo(SpecStatus.SPEC_APPROVED);
        // 재승인과 재구현 뒤에야 PRD 가 구현 완료로 오른다
        act(be, "submit", login("backend")).andExpect(status().isOk());
        act(be, "approve", login("backend")).andExpect(status().isOk());
        assertThat(doc(prd).getStatus()).isEqualTo(SpecStatus.SPEC_APPROVED);
        toImplemented(be, "backend");
        assertThat(doc(prd).getStatus()).isEqualTo(SpecStatus.IMPLEMENTED);
    }

    @Test
    void reapprovingReopenedDocFlagsApprovedOrLaterSiblingsOnly() throws Exception {
        String prd = prdWithAreas("[\"BE\",\"FE\",\"DATA\"]");
        String be = approvedTech(prd, "BE", "backend");
        String fe = approvedTech(prd, "FE", "frontend");
        String data = approvedTech(prd, "DATA", "data");
        toInImplementation(be, "backend");
        toInImplementation(fe, "frontend");
        toInImplementation(data, "data");
        String backend = login("backend");
        // 구현 중에 다시 열려 DRAFT 가 된 형제는 재승인 전이라 표시를 받지 않는다
        reopen(data, login("data"), REASON).andExpect(status().isOk());

        // 다시 열기만으로는 아무에게도 표시하지 않는다
        reopen(be, backend, REASON).andExpect(status().isOk());
        assertThat(eventsOf(fe, SpecAction.SIBLING_REVISED)).isEmpty();
        mvc.perform(get("/api/v1/specs/" + fe).header("Authorization", backend))
            .andExpect(jsonPath("$.data.siblingChanged").value(false))
            .andExpect(jsonPath("$.data.siblingChangedAreas").isEmpty());

        act(be, "submit", backend).andExpect(status().isOk());
        assertThat(eventsOf(fe, SpecAction.SIBLING_REVISED)).isEmpty();
        act(be, "approve", backend).andExpect(status().isOk());

        mvc.perform(get("/api/v1/specs/" + fe).header("Authorization", backend))
            .andExpect(jsonPath("$.data.status").value("IN_IMPLEMENTATION"))
            .andExpect(jsonPath("$.data.siblingChanged").value(true))
            .andExpect(jsonPath("$.data.siblingChangedAreas[0]").value("BE"))
            .andExpect(jsonPath("$.data.siblingChangedAreas.length()").value(1));
        assertThat(doc(fe).getStatus()).isEqualTo(SpecStatus.IN_IMPLEMENTATION);
        assertThat(eventsOf(fe, SpecAction.SIBLING_REVISED)).singleElement().satisfies(e -> {
            assertThat(e.getFromStatus()).isEqualTo(SpecStatus.IN_IMPLEMENTATION);
            assertThat(e.getToStatus()).isEqualTo(SpecStatus.IN_IMPLEMENTATION);
            assertThat(e.getActor()).isEqualTo("system");
            assertThat(e.getComment()).contains("BE");
        });
        // DRAFT 형제와 재승인한 문서 자신은 표시를 받지 않는다
        mvc.perform(get("/api/v1/specs/" + data).header("Authorization", backend))
            .andExpect(jsonPath("$.data.siblingChanged").value(false));
        mvc.perform(get("/api/v1/specs/" + be).header("Authorization", backend))
            .andExpect(jsonPath("$.data.siblingChanged").value(false));
        assertThat(eventsOf(data, SpecAction.SIBLING_REVISED)).isEmpty();
        assertThat(eventsOf(be, SpecAction.SIBLING_REVISED)).isEmpty();

        // 목록 응답에도 같은 표시가 실린다
        String listed = mvc.perform(get("/api/v1/specs/" + prd + "/tech-docs").header("Authorization", backend))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<Boolean>>read(listed, "$.data[?(@.id=='" + fe + "')].siblingChanged")).containsExactly(true);
        assertThat(JsonPath.<List<List<String>>>read(listed, "$.data[?(@.id=='" + fe + "')].siblingChangedAreas"))
            .containsExactly(List.of("BE"));

        // 같은 재승인은 한 번만 퍼진다. 이미 승인된 문서에 승인을 반복해도 새 표시가 없다
        act(be, "approve", backend).andExpect(status().isOk());
        assertThat(eventsOf(fe, SpecAction.SIBLING_REVISED)).hasSize(1);
    }

    @Test
    void firstApprovalNeverFlagsSiblings() throws Exception {
        String prd = prdWithAreas("[\"BE\",\"FE\"]");
        String be = approvedTech(prd, "BE", "backend");
        String fe = approvedTech(prd, "FE", "frontend");

        assertThat(eventsOf(be, SpecAction.SIBLING_REVISED)).isEmpty();
        assertThat(eventsOf(fe, SpecAction.SIBLING_REVISED)).isEmpty();
        mvc.perform(get("/api/v1/specs/" + be).header("Authorization", login("backend")))
            .andExpect(jsonPath("$.data.siblingChanged").value(false));
    }

    @Test
    void approvedSiblingNotYetImplementingIsFlaggedToo() throws Exception {
        String prd = prdWithAreas("[\"BE\",\"FE\"]");
        String be = approvedTech(prd, "BE", "backend");
        String fe = approvedTech(prd, "FE", "frontend");
        toInImplementation(be, "backend");
        reopen(be, login("backend"), REASON).andExpect(status().isOk());
        act(be, "submit", login("backend")).andExpect(status().isOk());
        act(be, "approve", login("backend")).andExpect(status().isOk());

        mvc.perform(get("/api/v1/specs/" + fe).header("Authorization", login("viewer")))
            .andExpect(jsonPath("$.data.status").value("APPROVED"))
            .andExpect(jsonPath("$.data.siblingChangedAreas[0]").value("BE"));
    }

    @Test
    void areaRoleAcknowledgesSiblingChangeAndOtherRolesCannot() throws Exception {
        String prd = prdWithAreas("[\"BE\",\"FE\"]");
        String be = approvedTech(prd, "BE", "backend");
        String fe = approvedTech(prd, "FE", "frontend");
        toInImplementation(be, "backend");
        toInImplementation(fe, "frontend");
        reopen(be, login("backend"), REASON).andExpect(status().isOk());
        act(be, "submit", login("backend")).andExpect(status().isOk());
        act(be, "approve", login("backend")).andExpect(status().isOk());
        long feEvents = eventsOf(fe).size();

        ackSibling(fe, login("backend")).andExpect(status().isForbidden());
        ackSibling(fe, login("planner")).andExpect(status().isForbidden());
        ackSibling(fe, "Bearer nope").andExpect(status().isUnauthorized());
        assertThat(eventsOf(fe)).hasSize((int) feEvents);
        assertThat(doc(fe).getSiblingChangedAreas()).hasSize(1);

        postJson("/api/v1/specs/" + fe + "/acknowledge-sibling-change", login("frontend"), "{\"comment\":\"영향 없음\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.siblingChanged").value(false))
            .andExpect(jsonPath("$.data.siblingChangedAreas").isEmpty())
            .andExpect(jsonPath("$.data.status").value("IN_IMPLEMENTATION"));
        assertThat(eventsOf(fe, SpecAction.ACKNOWLEDGE_SIBLING_CHANGE)).singleElement().satisfies(e -> {
            assertThat(e.getComment()).isEqualTo("영향 없음");
            assertThat(e.getActorRole()).isEqualTo("FRONTEND");
        });

        // 표시가 없을 때의 확인은 이력 없이 성공한다
        long afterAck = eventsOf(fe).size();
        ackSibling(fe, login("frontend")).andExpect(status().isOk());
        assertThat(eventsOf(fe)).hasSize((int) afterAck);

        // PRD 에는 영향 확인 대상이 없다
        ackSibling(prd, login("planner")).andExpect(status().isConflict());
    }
}
