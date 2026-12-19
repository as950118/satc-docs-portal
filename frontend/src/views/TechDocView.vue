<template>
  <el-main class="spec-editor" v-loading="loading">
    <SpecToolbar :label="isNew ? `새 ${kindMeta?.label || '기술문서'}` : (kindMeta?.label || '')" :spec="spec"
      :approved="spec?.status === 'APPROVED'" :back-to="`/specs?kind=${kind || 'PRD'}`">
      <el-button v-if="editable" :type="isNew ? 'primary' : 'default'" :loading="saving" data-test="save" @click="save">저장</el-button>
      <el-button v-if="reopenable" type="danger" plain :loading="saving" data-test="reopen" @click="reopen">다시 열기</el-button>
      <el-button v-if="canDecide" type="danger" plain :loading="saving" data-test="request-changes" @click="requestChanges">변경 요청</el-button>
      <el-button v-if="editable && !isNew" type="primary" :loading="saving" data-test="submit" @click="submit">검토 요청</el-button>
      <el-button v-if="canDecide" type="primary" :loading="saving" data-test="approve" @click="approve">승인</el-button>
    </SpecToolbar>

    <el-alert v-if="staleNotice" type="warning" :closable="false" show-icon class="notice" data-test="stale-banner">
      <template #title>
        다른 사용자가 이 기술문서를 변경했습니다. 편집 중인 내용은 그대로 두었습니다.
        <el-button link type="primary" data-test="stale-refresh" @click="refreshSpec">새로고침</el-button>
      </template>
    </el-alert>

    <div v-if="prd" class="prd-link" data-test="prd-link">
      상위 PRD:
      <router-link :to="`/specs/${prd.id}`">{{ prd.title }}</router-link>
      <el-tag size="small" effect="plain">v{{ prd.revision }}</el-tag>
      <el-tag size="small" :type="SPEC_STATUS[prd.status]?.tag" :class="statusClass(prd.status)">{{ SPEC_STATUS[prd.status]?.label || prd.status }}</el-tag>
    </div>

    <el-alert v-if="spec?.prdChanged" type="error" :closable="false" show-icon class="notice" data-test="prd-changed">
      <template #title>
        <template v-if="inImpl">
          PRD가 v{{ spec.prdRevision }}에서 v{{ prd?.revision }}(으)로 바뀌었습니다. 구현 영향을 확인하세요.
          <el-button v-if="canImplement(kind)" size="small" type="danger" :loading="saving" data-test="ack-prd-change"
            @click="acknowledge">영향 확인 완료</el-button>
        </template>
        <template v-else>
          PRD가 v{{ spec.prdRevision }}에서 v{{ prd?.revision }}(으)로 바뀌어 다시 검토해야 합니다. 영역 담당자가 승인하면 표시가 사라집니다.
        </template>
      </template>
    </el-alert>

    <el-alert v-if="spec?.siblingChanged" type="warning" :closable="false" show-icon class="notice" data-test="sibling-changed">
      <template #title>
        {{ siblingAreaNames }} 기술문서가 구현 중 다시 열렸다 재승인되었습니다. 이 영역 구현에 영향이 있는지 확인하세요.
        <el-button v-if="canImplement(kind)" size="small" type="warning" :loading="saving" data-test="ack-sibling-change"
          @click="acknowledgeSibling">영향 확인</el-button>
      </template>
    </el-alert>

    <el-alert v-if="spec && !authorRole && !inImpl && spec.status !== 'IN_REVIEW'" type="info" :closable="false" show-icon class="notice"
      title="PLANNER 또는 해당 영역 역할만 작성할 수 있습니다. 읽기 전용으로 표시됩니다." />
    <el-alert v-else-if="spec?.status === 'IN_REVIEW' && !reviewer" type="info" :closable="false" show-icon class="notice"
      :title="`검토 중입니다. ${kindMeta?.label} 영역 역할만 승인하거나 변경을 요청할 수 있습니다.`" />
    <el-alert v-else-if="spec?.status === 'APPROVED'" type="success" :closable="false" show-icon class="notice"
      title="승인된 기술문서는 수정할 수 없습니다." />
    <el-alert v-else-if="spec?.status === 'CHANGES_REQUESTED'" type="warning" :closable="false" show-icon class="notice"
      title="변경이 요청되었습니다. 이력의 코멘트를 확인하고 수정한 뒤 다시 검토를 요청하세요." />

    <el-input v-model="title" placeholder="제목" :readonly="!editable" class="title-input" />

    <div class="panes" ref="panesRef">
      <el-input v-if="editable" v-model="body" type="textarea" :rows="28" resize="none" class="pane" placeholder="Markdown" />
      <div class="pane preview markdown-body" data-test="preview" v-html="rendered"></div>
    </div>

    <div v-if="canDecide" class="decision" data-test="decision">
      <el-input v-model="comment" type="textarea" :rows="3" placeholder="코멘트 (변경 요청 시 필수)" />
      <div v-if="commentError" class="error" data-test="comment-error">{{ commentError }}</div>
    </div>

    <ImplementationPanel v-if="spec && (spec.status === 'APPROVED' || inImpl)" :spec="spec" :prd-status="prd?.status"
      @updated="onImplUpdated" @reload="load" />

    <template v-if="spec">
      <h3>이력</h3>
      <SpecCommentBox :spec="spec" @updated="(data) => (spec = data)" />
      <el-timeline data-test="events">
        <el-timeline-item v-for="(ev, i) in spec.events" :key="i" :timestamp="formatTime(ev.at)" placement="top">
          <strong>{{ actionLabel(ev.action) }}</strong>
          <span v-if="ev.toStatus" class="transition">{{ ev.fromStatus ? `${statusLabel(ev.fromStatus)} → ` : '' }}{{ statusLabel(ev.toStatus) }}</span>
          <div class="meta">
            <template v-if="ev.action === 'AGGREGATE'">시스템 (PRD 자동 집계)</template>
            <template v-else>{{ ev.actor }}<span v-if="ev.actorRole"> ({{ ev.actorRole }})</span></template>
          </div>
          <div v-if="ev.comment" class="meta">{{ ev.comment }}</div>
        </el-timeline-item>
      </el-timeline>
    </template>
  </el-main>
</template>

<script setup>
import { AREA_META, SPEC_KIND, SPEC_STATUS, actionLabel, canAuthorTech, canImplement, canReopen, canReview, specApiMethods, statusClass, statusLabel } from '@/api/specs'
import ImplementationPanel from '@/components/ImplementationPanel.vue'
import SpecCommentBox from '@/components/SpecCommentBox.vue'
import SpecToolbar from '@/components/SpecToolbar.vue'
import { formatTime } from '@/utils/format'
import { ElMessage, ElMessageBox } from 'element-plus'
import MarkdownIt from 'markdown-it'
import { useSyncScroll } from '@/composables/useSyncScroll'
import { getClientId } from '@/api/clientId'
import { LIVE_EVENT } from '@/composables/liveEventsCore'
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

const md = new MarkdownIt({ html: false, linkify: true })
const route = useRoute()
const router = useRouter()

// 새 문서는 /specs/:prdId/tech/new?area=BE, 기존 문서는 /tech-docs/:id
const isNew = computed(() => !route.params.id)
const spec = ref(null)
const prd = ref(null)
const title = ref('')
const body = ref('')
const comment = ref('')
const commentError = ref('')
const loading = ref(false)
const saving = ref(false)

const kind = computed(() => (isNew.value ? AREA_META[String(route.query.area).toUpperCase()]?.kind : spec.value?.kind))
const kindMeta = computed(() => SPEC_KIND[kind.value])
const authorRole = computed(() => canAuthorTech(kind.value))
const reviewer = computed(() => canReview(kind.value))
const editable = computed(() =>
  authorRole.value && (isNew.value || ['DRAFT', 'CHANGES_REQUESTED'].includes(spec.value?.status)))
const canDecide = computed(() => reviewer.value && spec.value?.status === 'IN_REVIEW')
const inImpl = computed(() => ['IN_IMPLEMENTATION', 'IMPL_IN_REVIEW', 'IMPLEMENTED'].includes(spec.value?.status))
const reopenable = computed(() =>
  ['IN_IMPLEMENTATION', 'IMPL_IN_REVIEW'].includes(spec.value?.status) && canReopen(kind.value))
const siblingAreaNames = computed(() =>
  (spec.value?.siblingChangedAreas || []).map((a) => AREA_META[a]?.label || a).join(', '))
const rendered = computed(() => md.render(body.value || ''))

const panesRef = ref(null)
useSyncScroll(panesRef, editable)

const apply = (data) => {
  spec.value = data
  title.value = data.title
  body.value = data.body
}

// 구현 승인으로 PRD가 IMPLEMENTED로 집계될 수 있으므로 상위 PRD를 다시 읽는다.
const onImplUpdated = async (data) => {
  apply(data)
  await loadPrd(data.prdId)
}

const loadPrd = async (id) => {
  try {
    prd.value = await specApiMethods.get(id)
  } catch (e) {
    prd.value = null
  }
}

const load = async () => {
  comment.value = ''
  commentError.value = ''
  loading.value = true
  try {
    if (isNew.value) {
      const meta = AREA_META[String(route.query.area).toUpperCase()]
      if (!meta || !canAuthorTech(meta.kind)) {
        router.replace(`/specs/${route.params.prdId}`)
        return
      }
      spec.value = null
      const [tpl] = await Promise.all([specApiMethods.getTechTemplate(meta.area), loadPrd(route.params.prdId)])
      body.value = tpl.markdown
      title.value = prd.value ? `${prd.value.title} ${meta.label}` : meta.label
    } else {
      apply(await specApiMethods.get(route.params.id))
      await loadPrd(spec.value.prdId)
    }
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

// 409는 최신 상태로 다시 불러와 화면과 서버를 맞춘다.
const run = async (action) => {
  saving.value = true
  try {
    await action()
  } catch (e) {
    ElMessage.error(e.message)
    if (e.status === 409 && !isNew.value) {
      await load()
    }
  } finally {
    saving.value = false
  }
}

const isDirty = () => title.value !== spec.value.title || body.value !== spec.value.body

const save = () => run(async () => {
  if (!title.value.trim()) {
    ElMessage.warning('제목을 입력하세요.')
    return
  }
  if (isNew.value) {
    const created = await specApiMethods.createTechDoc(
      route.params.prdId, String(route.query.area).toUpperCase(), title.value, body.value)
    ElMessage.success('기술문서를 저장했습니다.')
    router.replace(`/tech-docs/${created.id}`)
    return
  }
  apply(await specApiMethods.update(spec.value.id, title.value, body.value))
  ElMessage.success('저장했습니다.')
})

// 제출은 DRAFT에서만 가능하고 CHANGES_REQUESTED는 저장해야 DRAFT가 되므로, 변경 요청 후 재제출은 저장을 거친다.
const submit = () => run(async () => {
  if (spec.value.status === 'CHANGES_REQUESTED' || isDirty()) {
    apply(await specApiMethods.update(spec.value.id, title.value, body.value))
  }
  apply(await specApiMethods.submit(spec.value.id))
  ElMessage.success('검토를 요청했습니다.')
})

const approve = () => run(async () => {
  commentError.value = ''
  apply(await specApiMethods.approve(spec.value.id, comment.value.trim()))
  comment.value = ''
  ElMessage.success('승인했습니다.')
  await loadPrd(spec.value.prdId)
  if (prd.value?.status === 'SPEC_APPROVED') {
    ElMessage.success('모든 영역이 승인되어 PRD가 명세 승인 상태가 되었습니다.')
  }
})

const acknowledge = () => run(async () => {
  apply(await specApiMethods.acknowledgePrdChange(spec.value.id))
  ElMessage.success('PRD 변경 영향 확인을 기록했습니다.')
})

const acknowledgeSibling = () => run(async () => {
  apply(await specApiMethods.acknowledgeSiblingChange(spec.value.id))
  ElMessage.success('다른 영역 변경 확인을 기록했습니다.')
})

// 다시 열면 DRAFT 로 돌아가 검토를 다시 거치므로 사유를 반드시 받는다. 취소하면 아무것도 바꾸지 않는다.
const reopen = async () => {
  let reason
  try {
    ({ value: reason } = await ElMessageBox.prompt(
      '구현 중 설계가 틀렸다고 판단한 사유를 입력하세요. 문서는 초안으로 돌아가고 연결된 PR은 유지됩니다.', '기술문서 다시 열기',
      {
        confirmButtonText: '다시 열기',
        cancelButtonText: '취소',
        inputType: 'textarea',
        inputValidator: (v) => !!(v && v.trim()) || '사유가 필요합니다.',
      }))
  } catch {
    return
  }
  await run(async () => {
    apply(await specApiMethods.reopen(spec.value.id, reason.trim()))
    ElMessage.success('기술문서를 초안으로 다시 열었습니다. 수정한 뒤 검토를 요청하세요.')
  })
}

const requestChanges = () => run(async () => {
  if (!comment.value.trim()) {
    commentError.value = '변경 요청에는 코멘트가 필요합니다.'
    return
  }
  commentError.value = ''
  apply(await specApiMethods.requestChanges(spec.value.id, comment.value.trim()))
  comment.value = ''
  ElMessage.success('변경을 요청했습니다.')
})

// 실시간 이벤트: 열어 둔 기술문서가 다른 사용자에게 바뀌면 편집 중이 아닐 때만 다시 읽고, 편집 중이면 배너만 띄운다.
const staleNotice = ref(false)
const isEditing = () => editable.value && !!spec.value && (title.value !== spec.value.title || body.value !== spec.value.body)
const refreshSpec = async () => {
  await load()
  staleNotice.value = false
}
const onLiveEvent = async (e) => {
  const evt = e.detail
  if (evt?.type !== 'spec.changed' || isNew.value || evt.id !== route.params.id) return
  if (evt.originId === getClientId()) return
  if (isEditing()) {
    staleNotice.value = true
    return
  }
  try {
    const data = await specApiMethods.get(route.params.id)
    if (!isEditing()) {
      apply(data)
      await loadPrd(data.prdId)
    } else {
      staleNotice.value = true
    }
  } catch (err) {
    console.error('스펙 재조회 실패:', err)
  }
}
watch(() => route.params.id, () => { staleNotice.value = false })
onMounted(() => window.addEventListener(LIVE_EVENT, onLiveEvent))
onBeforeUnmount(() => window.removeEventListener(LIVE_EVENT, onLiveEvent))

watch(() => [route.params.id, route.params.prdId, route.query.area], load, { immediate: true })
</script>

<style scoped>
.spec-editor { padding: 40px; overflow: auto; }
.transition { margin-left: 6px; }
.prd-link { display: flex; align-items: center; gap: 8px; margin-bottom: 16px; }
.notice, .title-input { margin-bottom: 16px; }
.panes { display: flex; gap: 16px; }
.pane { flex: 1; min-width: 0; }
.preview { background: var(--mt-canvas); border: 1px solid var(--mt-hairline); border-radius: var(--mt-r-sm); padding: 12px 16px; max-height: 640px; overflow: auto; }
.decision { margin-top: 16px; }
.error { color: var(--mt-error); font-size: 13px; margin-top: 4px; }
.meta { color: var(--mt-stone); font-size: 13px; }
</style>
