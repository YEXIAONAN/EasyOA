import { afterEach, expect, it, vi } from 'vitest'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { taskApi } from '@/api/modules/tasks'
import { ApiError } from '@/api/errors'
import MyTasksView from '@/views/MyTasksView.vue'
import type { TaskCard } from '@/api/types'
import type { PageResult } from '@/api/client'
import { context, task } from './helpers'

vi.mock('@/api/modules/tasks', () => ({ taskApi: { my: vi.fn() } }))
let wrapper: VueWrapper | undefined
afterEach(() => wrapper?.unmount())
const populated: PageResult<TaskCard> = { items: [task], page: 1, size: 15, total: 1, totalPages: 1 }
const empty: PageResult<TaskCard> = { items: [], page: 1, size: 15, total: 0, totalPages: 0 }
async function render() {
  const env = await context('/my-tasks')
  wrapper = mount(MyTasksView, { global: env.global }); await flushPromises(); return wrapper
}
it('重新获得焦点后读取新范围，移除旧任务', async () => {
  vi.mocked(taskApi.my).mockResolvedValueOnce(populated).mockResolvedValue(empty)
  const page = await render()
  expect(page.text()).toContain(task.title)
  window.dispatchEvent(new Event('focus')); await flushPromises()
  expect(page.text()).not.toContain(task.title)
  expect(page.text()).toContain('没有符合条件的任务')
})
it('权限或请求失效时清空旧内容并允许重试', async () => {
  vi.mocked(taskApi.my).mockResolvedValueOnce(populated).mockRejectedValue(new ApiError('NOT_FOUND', '项目不存在或无权访问'))
  const page = await render()
  window.dispatchEvent(new Event('focus')); await flushPromises()
  expect(page.text()).not.toContain(task.title)
  expect(page.text()).toContain('项目不存在或无权访问')
})
it('较早返回的旧请求不能覆盖新的权限范围', async () => {
  let resolveOld: ((result: PageResult<TaskCard>) => void) | undefined
  vi.mocked(taskApi.my).mockReturnValueOnce(new Promise(resolve => { resolveOld = resolve })).mockResolvedValue(empty)
  const page = await render()
  window.dispatchEvent(new Event('focus')); await flushPromises()
  resolveOld?.(populated); await flushPromises()
  expect(page.text()).not.toContain(task.title)
})
