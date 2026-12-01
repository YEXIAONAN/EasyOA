import { afterEach, expect, it, vi } from 'vitest'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { securityApi } from '@/api/modules/security'
import { authApi } from '@/api/modules/auth'
import { ApiError } from '@/api/errors'
import MfaEnrollmentDialog from '@/components/security/MfaEnrollmentDialog.vue'
import LoginView from '@/views/LoginView.vue'
import { button, context, currentUser } from './helpers'

vi.mock('qrcode', () => ({ default: { toCanvas: vi.fn().mockResolvedValue(undefined) } }))
vi.mock('@/api/modules/security', () => ({ securityApi: { startEnrollment: vi.fn(), confirmEnrollment: vi.fn(), cancelEnrollment: vi.fn().mockResolvedValue(undefined) } }))
vi.mock('@/api/modules/auth', () => ({ authApi: { csrf: vi.fn().mockResolvedValue(undefined), login: vi.fn() } }))
let wrapper: VueWrapper | undefined
afterEach(() => wrapper?.unmount())
const secret = 'SYNTHETICENROLLMENTSECRET'
const codes = ['01234567-89abcdef-01234567-89abcdef']
async function enroll() {
  vi.mocked(securityApi.startEnrollment).mockResolvedValue({ secret, account: 'member', issuer: 'EasyOA', otpauthUri: 'otpauth://synthetic' })
  const env = await context('/security')
  wrapper = mount(MfaEnrollmentDialog, { props: { modelValue: false }, global: env.global })
  await wrapper.setProps({ modelValue: true }); await flushPromises(); return wrapper
}
it('绑定后只展示一次恢复码，清除明文 Secret，关闭后清除恢复码', async () => {
  vi.mocked(securityApi.confirmEnrollment).mockResolvedValue({ enabled: true, recoveryCodes: codes })
  const dialog = await enroll()
  expect(dialog.text()).toContain(secret)
  await dialog.get('input').setValue('123456'); await button(dialog, '确认绑定').trigger('click'); await flushPromises()
  expect(dialog.text()).not.toContain(secret)
  expect(dialog.text()).toContain(codes[0])
  expect(securityApi.confirmEnrollment).toHaveBeenCalledWith('123456')
  await dialog.setProps({ modelValue: false }); await flushPromises()
  expect(dialog.text()).not.toContain(codes[0])
  expect(dialog.emitted('bound')).toHaveLength(1)
  expect(securityApi.cancelEnrollment).not.toHaveBeenCalled()
})
it('错误验证码保持绑定流程并显示稳定错误', async () => {
  vi.mocked(securityApi.confirmEnrollment).mockRejectedValue(new ApiError('TOTP_INVALID', '验证码错误'))
  const dialog = await enroll()
  await dialog.get('input').setValue('123456'); await button(dialog, '确认绑定').trigger('click'); await flushPromises()
  expect(dialog.text()).toContain('验证码错误')
  expect(dialog.emitted('bound')).toBeUndefined()
})
it('未确认时关闭会作废待绑定密钥', async () => {
  const dialog = await enroll()
  await dialog.setProps({ modelValue: false }); await flushPromises()
  expect(securityApi.cancelEnrollment).toHaveBeenCalledOnce()
  expect(dialog.text()).not.toContain(secret)
})
it('恢复码登录使用专用字段，并跳转到受限绑定入口', async () => {
  vi.mocked(authApi.login).mockResolvedValue({ ...currentUser, mfaSetupRequired: true })
  const env = await context('/login')
  wrapper = mount(LoginView, { global: env.global })
  const inputs = wrapper.findAll('input')
  await inputs[0]!.setValue('member'); await inputs[1]!.setValue('synthetic-password')
  await button(wrapper, '无法使用动态口令？使用恢复码').trigger('click')
  await wrapper.get('input[placeholder="xxxxxxxx-xxxxxxxx-xxxxxxxx-xxxxxxxx"]').setValue(codes[0])
  await wrapper.get('form').trigger('submit'); await flushPromises()
  expect(authApi.login).toHaveBeenCalledWith({ username: 'member', password: 'synthetic-password', totpCode: undefined, recoveryCode: codes[0] })
  expect(env.router.currentRoute.value.name).toBe('mfa-setup')
})
