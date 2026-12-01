<script setup lang="ts">
defineProps<{ codes: string[] }>()
</script>

<template>
  <section class="recovery-codes" aria-label="一次性恢复码">
    <p role="alert">请现在离线保存这些恢复码。明文仅显示这一次；每个码只能使用一次。生成新码后旧码作废。</p>
    <ul>
      <li v-for="code in codes" :key="code"><code>{{ code }}</code></li>
    </ul>
    <p>恢复时仍需账号密码；之后必须重新绑定动态口令才能访问工作空间。</p>
  </section>
</template>

<style scoped>
.recovery-codes { display: flex; flex-direction: column; gap: var(--easy-space-3); font-size: var(--easy-text-sm); }
ul { display: grid; gap: var(--easy-space-2); padding: var(--easy-space-3); border: 1px solid var(--easy-border); border-radius: var(--easy-radius-md); background: var(--easy-surface-sunken); }
code { font-size: var(--easy-text-xs); overflow-wrap: anywhere; }
</style>
