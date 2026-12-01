<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import EasyButton from '@/components/easy/EasyButton.vue'
import MfaEnrollmentDialog from '@/components/security/MfaEnrollmentDialog.vue'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const router = useRouter()
const open = ref(false)
const error = ref<string | null>(null)
async function leave(): Promise<void> {
  try { await auth.logout(); await router.replace({ name: 'login' }) }
  catch { error.value = '退出失败，请重试；绑定完成后需重新登录。' }
}
</script>

<template>
  <main class="mfa-setup easy-card">
    <h1>重新绑定动态口令</h1>
    <p>当前会话仅用于绑定，10 分钟后失效。完成绑定并保存恢复码后，请使用密码与新的动态口令重新登录。</p>
    <p>绑定完成前无法访问项目、任务、审批或管理功能。</p>
    <p v-if="error" role="alert">{{ error }}</p>
    <EasyButton variant="primary" @click="open = true">开始绑定</EasyButton>
    <EasyButton @click="leave">退出登录</EasyButton>
    <MfaEnrollmentDialog v-model="open" @bound="leave" />
  </main>
</template>

<style scoped>
.mfa-setup { max-width: 560px; margin: 8vh auto; padding: var(--easy-space-6); display: flex; flex-direction: column; gap: var(--easy-space-4); }
h1 { font-size: var(--easy-text-xl); font-weight: 600; }
p { font-size: var(--easy-text-sm); color: var(--easy-text-2); line-height: 1.7; }
</style>
