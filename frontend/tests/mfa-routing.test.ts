import { createPinia, setActivePinia } from 'pinia'
import { expect, it, vi } from 'vitest'
import router from '@/router'
import { useAuthStore } from '@/stores/auth'
import { currentUser } from './helpers'

it('受限会话刷新或直接导航业务页面时都回到绑定入口', async () => {
  window.scrollTo = vi.fn()
  setActivePinia(createPinia())
  const auth = useAuthStore(); auth.bootstrapped = true; auth.user = { ...currentUser, mfaSetupRequired: true }
  await router.push('/projects/1')
  expect(router.currentRoute.value.name).toBe('mfa-setup')
  await router.push('/settings')
  expect(router.currentRoute.value.name).toBe('mfa-setup')
  await router.push('/about')
  expect(router.currentRoute.value.name).toBe('about')
})
