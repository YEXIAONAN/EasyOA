import { defineComponent } from 'vue'
import { createPinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import type { VueWrapper } from '@vue/test-utils'
import type { CurrentUser, ProjectDetail, TaskCard } from '@/api/types'

export const Button = defineComponent({
  props: ['disabled', 'loading', 'nativeType'], emits: ['click'],
  template: '<button :type="nativeType || \'button\'" :disabled="disabled || loading" @click="$emit(\'click\', $event)"><slot /></button>',
})
export const Input = defineComponent({
  props: ['modelValue', 'label', 'placeholder', 'type'], emits: ['update:modelValue'],
  template: '<label>{{ label }}<input :value="modelValue" :placeholder="placeholder" :type="type || \'text\'" @input="$emit(\'update:modelValue\', $event.target.value)" /></label>',
})
export const Dialog = defineComponent({
  props: ['modelValue', 'title'], emits: ['update:modelValue'],
  template: '<section v-if="modelValue" role="dialog"><h2>{{ title }}</h2><slot /><slot name="footer" /></section>',
})
export const stubs = {
  EasyButton: Button, EasyInput: Input, EasyDialog: Dialog, EasySelect: true,
  TaskBoard: true, TaskCreateDialog: true, TaskDetailDrawer: true, TaskBlockedDialog: true,
  ElIcon: true, ElSlider: true, ElPagination: true,
  ElTabs: { template: '<div><slot /></div>' }, ElTabPane: { template: '<div><slot /></div>' },
}
export async function context(path = '/projects/1') {
  const router = createRouter({ history: createMemoryHistory(), routes: [
    { path: '/projects/:id', name: 'project-detail', component: { template: '<div />' } },
    { path: '/projects/:id/board', name: 'project-board', component: { template: '<div />' } },
    ...['my-tasks', 'login', 'workspace', 'mfa-setup', 'security', 'about'].map(name => ({ path: '/'+name, name, component: { template: '<div />' } })),
  ] })
  await router.push(path)
  return { router, global: { plugins: [createPinia(), router], stubs } }
}
export function button(wrapper: VueWrapper, text: string) {
  const target = wrapper.findAll('button').find(item => item.text() === text)
  if (!target) throw new Error('Missing button: '+text)
  return target
}
export const currentUser: CurrentUser = { id: 1, username: 'member', displayName: 'Member', systemRole: 'MEMBER', totpEnabled: false, setupRequired: false, mfaSetupRequired: false }
export const project: ProjectDetail = {
  id: 1, name: '授权项目', status: 'ACTIVE', progress: 0, members: [], createdAt: '2026-10-01', updatedAt: '2026-10-01',
  permissions: { canEditInfo: false, canChangeStatus: false, canManageMembers: false, canSetDeputy: false, canTransferOwner: false, canArchive: false },
}
export const task: TaskCard = {
  id: 1, projectId: 1, projectName: '原项目', title: '权限失效后不能保留此任务', priority: 'MEDIUM',
  status: { id: 1, name: '待处理', systemType: 'TODO', sortOrder: 0 }, primaryAssignee: { id: 1, username: 'member', displayName: 'Member' },
  progress: 0, progressMode: 'MANUAL', blocked: false, blockerCount: 0, overdue: false, canManage: true, canFullControl: true, updatedAt: '2026-10-01',
}
