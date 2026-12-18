<template>
  <div v-if="visible" class="comment-box" data-test="comment-box">
    <el-input v-model="text" type="textarea" :rows="2" placeholder="코멘트 (상태는 바뀌지 않습니다)" data-test="comment-input" />
    <el-button type="primary" :loading="sending" :disabled="!text.trim()" data-test="comment-submit" @click="send">코멘트 남기기</el-button>
  </div>
</template>

<script setup>
import { canComment, specApiMethods } from '@/api/specs'
import { ElMessage } from 'element-plus'
import { computed, ref } from 'vue'

const props = defineProps({ spec: { type: Object, required: true } })
const emit = defineEmits(['updated'])

const text = ref('')
const sending = ref(false)

// 대체된 PRD 버전은 닫힌 이력이라 서버가 코멘트를 받지 않는다.
const visible = computed(() => canComment() && props.spec.status !== 'SUPERSEDED')

const send = async () => {
  sending.value = true
  try {
    emit('updated', await specApiMethods.comment(props.spec.id, text.value))
    text.value = ''
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    sending.value = false
  }
}
</script>

<style scoped>
.comment-box { display: flex; flex-direction: column; align-items: flex-start; gap: 8px; margin-bottom: 16px; }
</style>
