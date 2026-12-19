package com.docsportal.docs.persistence;

/**
 * 전이 표의 행동 축.
 *
 * convergent 가 true 이면 현재 상태가 이미 목표 상태일 때 오류 대신 성공(무동작)으로 응답한다.
 * commentRequired 가 true 이면 비어 있지 않은 코멘트가 있어야 한다.
 */
public enum SpecAction {
    CREATE(false, false),
    EDIT(false, false),
    SUBMIT(true, false),
    APPROVE(true, false),
    // 재요청을 무동작 성공으로 받으면 새 코멘트가 조용히 버려진다
    REQUEST_CHANGES(false, true),
    SET_TECH_AREAS(false, false),
    AGGREGATE(true, false),
    START_IMPLEMENTATION(true, false),
    // 상태가 바뀌지 않는 행이라 수렴할 목표가 없다. 같은 URL 중복은 서비스가 링크 단위로 멱등 처리한다
    LINK_PR(false, false),
    // 연결되지 않은 URL 삭제는 서비스가 링크 단위로 멱등 처리한다
    UNLINK_PR(false, false),
    SUBMIT_IMPLEMENTATION(true, false),
    APPROVE_IMPLEMENTATION(true, false),
    REQUEST_IMPL_CHANGES(false, true),
    // 새 버전 초안이 이미 있으면 서비스가 그 초안을 돌려준다
    NEW_VERSION(false, false),
    SUPERSEDE(false, false),
    PRD_REVISED(false, false),
    // 표시가 없으면 서비스가 이력 없이 성공으로 처리한다
    ACKNOWLEDGE_PRD_CHANGE(false, false),
    // 상태를 바꾸지 않는 자기 전이 행이라 수렴할 목표가 없다. 같은 코멘트를 두 번 남기는 것도 정상이므로 무동작으로 삼키지 않는다
    COMMENT(false, true),
    // 같은 다시 열기를 DRAFT 문서에 반복하면 새 사유가 조용히 버려지므로 무동작 성공이 아니라 409 로 받는다
    REOPEN(false, true),
    // 다른 영역 기술문서가 다시 열렸다 재승인됐다는 시스템 표시
    SIBLING_REVISED(false, false),
    // 표시가 없으면 서비스가 이력 없이 성공으로 처리한다
    ACKNOWLEDGE_SIBLING_CHANGE(false, false);

    private final boolean convergent;
    private final boolean commentRequired;

    SpecAction(boolean convergent, boolean commentRequired) {
        this.convergent = convergent;
        this.commentRequired = commentRequired;
    }

    public boolean isConvergent() {
        return convergent;
    }

    public boolean isCommentRequired() {
        return commentRequired;
    }
}
