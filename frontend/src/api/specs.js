import axios from 'axios'

import { apiBaseUrl } from '@/config'
import { authUtils } from './auth'
import { withClientId } from './clientId'

const specApi = axios.create({
  baseURL: `${apiBaseUrl}/api/v1/specs`,
  timeout: 10000,
  headers: { 'Content-Type': 'application/json' },
})

specApi.interceptors.request.use((config) => {
  const token = authUtils.getSessionId()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return withClientId(config)
})

// 상태를 바꾸는 요청이 성공하면 스펙 목록을 들고 있는 문서 트리가 다시 읽는다.
export const SPECS_CHANGED = 'specs-changed'

specApi.interceptors.response.use((response) => {
  if (response.config.method !== 'get') {
    window.dispatchEvent(new Event(SPECS_CHANGED))
  }
  return response
})

// 백엔드 오류 메시지에 섞인 상태·행동 enum 이름을 한글 라벨로 바꾼다.
const localize = (message) =>
  message.replace(/\b[A-Z][A-Z_]+\b/g, (token) => ACTION_LABEL[token] || SPEC_STATUS[token]?.label || token)

export class SpecApiError extends Error {
  constructor(status, message) {
    super(message)
    this.status = status
  }
}

// 백엔드는 실제 HTTP 상태 코드와 RestResponse 봉투를 함께 돌려준다.
const call = async (request) => {
  try {
    const { data } = await request
    return data.data
  } catch (error) {
    const status = error.response?.status ?? 0
    const message = error.response?.data?.errorMessage || error.message || '요청에 실패했습니다.'
    if (status === 401) {
      authUtils.logout()
      if (window.location.pathname !== '/login') {
        window.location.href = '/login'
      }
    }
    throw new SpecApiError(status, localize(message))
  }
}

export const specApiMethods = {
  getPrdTemplate: () => call(specApi.get('/templates/prd')),
  list: ({ kind = 'PRD', status, prdId, allVersions } = {}) =>
    call(specApi.get('', {
      params: { kind: kind || undefined, status: status || undefined, prdId: prdId || undefined, allVersions: allVersions || undefined },
    })),
  listPage: ({ kind = 'PRD', status, allVersions, q, page = 0, size = 20 } = {}) =>
    call(specApi.get('/page', {
      params: { kind: kind || undefined, status: status || undefined, allVersions: allVersions || undefined, q: q || undefined, page, size },
    })),
  listAll: () => call(specApi.get('')),
  get: (id) => call(specApi.get(`/${id}`)),
  create: (title, body) => call(specApi.post('', { title, body })),
  update: (id, title, body) => call(specApi.put(`/${id}`, { title, body })),
  approve: (id, comment) => call(specApi.post(`/${id}/approve`, comment ? { comment } : {})),
  submit: (id) => call(specApi.post(`/${id}/submit`, {})),
  requestChanges: (id, comment) => call(specApi.post(`/${id}/request-changes`, { comment })),
  comment: (id, comment) => call(specApi.post(`/${id}/comments`, { comment })),
  setTechAreas: (prdId, areas) => call(specApi.put(`/${prdId}/tech-areas`, { areas })),
  createTechDoc: (prdId, area, title, body) => call(specApi.post(`/${prdId}/tech-docs`, { area, title, body })),
  listTechDocs: (prdId) => call(specApi.get(`/${prdId}/tech-docs`)),
  getTechTemplate: (area) => call(specApi.get(`/templates/tech/${area}`)),
  startImplementation: (id, comment) => call(specApi.post(`/${id}/start-implementation`, comment ? { comment } : {})),
  linkPr: (id, url) => call(specApi.post(`/${id}/pr-links`, { url })),
  unlinkPr: (id, url) => call(specApi.delete(`/${id}/pr-links`, { params: { url } })),
  submitImplementation: (id, comment) => call(specApi.post(`/${id}/submit-implementation`, comment ? { comment } : {})),
  approveImplementation: (id, comment) => call(specApi.post(`/${id}/approve-implementation`, comment ? { comment } : {})),
  requestImplementationChanges: (id, comment) =>
    call(specApi.post(`/${id}/request-implementation-changes`, { comment })),
  newVersion: (prdId) => call(specApi.post(`/${prdId}/new-version`, {})),
  acknowledgePrdChange: (id, comment) =>
    call(specApi.post(`/${id}/acknowledge-prd-change`, comment ? { comment } : {})),
  reopen: (id, comment) => call(specApi.post(`/${id}/reopen`, { comment })),
  acknowledgeSiblingChange: (id, comment) =>
    call(specApi.post(`/${id}/acknowledge-sibling-change`, comment ? { comment } : {})),
}

export const SPEC_STATUS = {
  DRAFT: { label: '초안', tag: 'info' },
  PRD_APPROVED: { label: 'PRD 승인', tag: 'warning' },
  SPEC_APPROVED: { label: '명세 승인', tag: 'success' },
  IN_REVIEW: { label: '검토 중', tag: 'primary' },
  CHANGES_REQUESTED: { label: '변경 요청', tag: 'danger' },
  APPROVED: { label: '승인', tag: 'success' },
  IN_IMPLEMENTATION: { label: '구현 중', tag: 'primary' },
  IMPL_IN_REVIEW: { label: '구현 검토 중', tag: 'warning' },
  IMPLEMENTED: { label: '구현 완료', tag: 'success' },
  SUPERSEDED: { label: '이전 버전', tag: 'info' },
}

export const ACTION_LABEL = {
  CREATE: '생성',
  EDIT: '수정',
  SUBMIT: '검토 요청',
  APPROVE: '승인',
  REQUEST_CHANGES: '변경 요청',
  SET_TECH_AREAS: '필요 영역 선언',
  AGGREGATE: '자동 집계',
  START_IMPLEMENTATION: '구현 시작',
  LINK_PR: 'PR 연결',
  UNLINK_PR: 'PR 연결 해제',
  SUBMIT_IMPLEMENTATION: '구현 검토 요청',
  APPROVE_IMPLEMENTATION: '구현 승인',
  REQUEST_IMPL_CHANGES: '구현 변경 요청',
  NEW_VERSION: '새 버전 작성',
  SUPERSEDE: '새 버전으로 대체',
  PRD_REVISED: 'PRD 새 버전 반영',
  ACKNOWLEDGE_PRD_CHANGE: 'PRD 변경 영향 확인',
  COMMENT: '코멘트',
  REOPEN: '기술문서 다시 열기',
  SIBLING_REVISED: '다른 영역 문서 재승인',
  ACKNOWLEDGE_SIBLING_CHANGE: '다른 영역 변경 확인',
}

export const actionLabel = (action) => ACTION_LABEL[action] || action

// 상태별 색상 구분용 CSS 클래스 (styles/mintlify-theme.css 의 .st-*)
export const statusClass = (status) => `st-${String(status).toLowerCase().replace(/_/g, '-')}`

export const statusLabel = (status) => SPEC_STATUS[status]?.label || status

export const SPEC_KIND = {
  PRD: { label: 'PRD' },
  TECH_BE: { label: 'BE 기술문서', area: 'BE', role: 'BACKEND' },
  TECH_FE: { label: 'FE 기술문서', area: 'FE', role: 'FRONTEND' },
  TECH_DATA: { label: 'DATA 기술문서', area: 'DATA', role: 'DATA' },
}

export const TECH_AREAS = Object.entries(SPEC_KIND)
  .filter(([, meta]) => meta.area)
  .map(([kind, meta]) => ({ area: meta.area, kind, role: meta.role, label: meta.label }))

export const AREA_META = Object.fromEntries(TECH_AREAS.map((a) => [a.area, a]))

export const specPath = (spec) => (spec.kind === 'PRD' ? `/specs/${spec.id}` : `/tech-docs/${spec.id}`)

const IMPLEMENTATION_STATUSES = ['IN_IMPLEMENTATION', 'IMPL_IN_REVIEW', 'IMPLEMENTED']

// 구현 전 기술문서는 재검토로 돌아가고, 구현 중인 기술문서는 영향 확인이 남는다.
export const prdChangedLabel = (spec) => {
  if (!spec.prdChanged) return null
  return IMPLEMENTATION_STATUSES.includes(spec.status) ? 'PRD 변경 확인 필요' : 'PRD 변경'
}

// 다시 열렸다 재승인된 다른 영역이 있으면 영역 이름을 붙여 알린다.
export const siblingAreaNames = (spec) =>
  (spec?.siblingChangedAreas || []).map((a) => AREA_META[a]?.label || a).join(', ')

export const siblingChangedLabel = (spec) => {
  if (!spec.siblingChanged) return null
  return `다른 영역 변경 (${siblingAreaNames(spec)})`
}

export const canPlan = () => authUtils.hasRole('PLANNER')

export const canReview = (kind) => {
  const role = SPEC_KIND[kind]?.role
  return !!role && authUtils.hasRole(role)
}

// 코멘트는 상태를 바꾸지 않으므로 스펙 워크플로우 역할이면 누구나 남길 수 있다(조회 전용 USER 제외).
export const canComment = () => ['PLANNER', 'BACKEND', 'FRONTEND', 'DATA', 'REVIEWER'].some((r) => authUtils.hasRole(r))

// 작성과 제출은 PLANNER 또는 영역 역할, 검토(승인/변경 요청)는 영역 역할만 가능하다.
export const canAuthorTech = (kind) => canPlan() || canReview(kind)

// 구현 승인과 변경 요청은 영역과 무관하게 REVIEWER 역할만 가능하다.
export const canReviewImplementation = () => authUtils.hasRole('REVIEWER')

// 구현 시작, PR 연결과 해제, 구현 검토 요청은 해당 영역 역할만 가능하다.
export const canImplement = (kind) => canReview(kind)

// 구현 중인 기술문서는 해당 영역 역할이나 REVIEWER 가 설계가 틀렸다고 판단하면 DRAFT 로 다시 열 수 있다.
export const canReopen = (kind) => canImplement(kind) || canReviewImplementation()
