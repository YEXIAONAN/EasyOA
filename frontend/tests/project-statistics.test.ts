import { afterEach, describe, expect, it, vi } from 'vitest'
import { mount, flushPromises, type VueWrapper } from '@vue/test-utils'
import { projectApi } from '@/api/modules/projects'
import { taskApi } from '@/api/modules/tasks'
import { ApiError } from '@/api/errors'
import ProjectDetailView from '@/views/ProjectDetailView.vue'
import { context, project } from './helpers'
import type { ProjectDetail } from '@/api/types'

vi.mock('@/api/modules/projects', () => ({ projectApi: { detail: vi.fn() } }))
vi.mock('@/api/modules/tasks', () => ({ taskApi: { statistics: vi.fn(), list: vi.fn() } }))
let wrapper: VueWrapper | undefined
afterEach(() => wrapper?.unmount())
async function render() {
  vi.mocked(projectApi.detail).mockResolvedValue(project)
  const env = await context()
  wrapper = mount(ProjectDetailView, { global: env.global })
  await flushPromises()
  return wrapper
}
describe('项目全量统计', () => {
  it('直接显示后端 120 条聚合和比例，不请求第一页列表推导统计', async () => {
    vi.mocked(taskApi.statistics).mockResolvedValue({ total: 120, byType: { TODO: 30, ACTIVE: 30, REVIEW: 20, DONE: 30, CLOSED: 10 }, overdue: 79, blocked: 1, pendingAssignment: 2, completedRatio: 33 })
    const page = await render()
    expect(taskApi.list).not.toHaveBeenCalled()
    expect(taskApi.statistics).toHaveBeenCalledWith(1)
    expect(page.text()).toContain('120')
    expect(page.text()).toContain('40')
    expect(page.text()).toContain('33%')
    expect(page.text()).toContain('待派发：2')
  })
  it('空项目显示空态', async () => {
    vi.mocked(taskApi.statistics).mockResolvedValue({ total: 0, byType: { TODO: 0, ACTIVE: 0, REVIEW: 0, DONE: 0, CLOSED: 0 }, overdue: 0, blocked: 0, pendingAssignment: 0, completedRatio: 0 })
    expect((await render()).text()).toContain('还没有任务')
  })
  it('无权限时显示错误而不伪装为零', async () => {
    vi.mocked(taskApi.statistics).mockRejectedValue(new ApiError('NOT_FOUND', '项目不存在或无权访问'))
    const page = await render()
    expect(page.get('[role="alert"]').text()).toContain('无权访问')
    expect(page.text()).not.toContain('还没有任务')
  })
})

it('切换项目后旧详情请求不能混入新项目统计', async () => {
  let resolveOld: ((value: ProjectDetail) => void) | undefined
  vi.mocked(projectApi.detail).mockImplementation(id => id === 1 ? new Promise(resolve => { resolveOld = resolve }) : Promise.resolve({ ...project, id: 2, name: '新的授权项目' }))
  vi.mocked(taskApi.statistics).mockResolvedValue({ total: 0, byType: { TODO: 0, ACTIVE: 0, REVIEW: 0, DONE: 0, CLOSED: 0 }, overdue: 0, blocked: 0, pendingAssignment: 0, completedRatio: 0 })
  const env = await context()
  wrapper = mount(ProjectDetailView, { global: env.global }); await flushPromises()
  await env.router.push('/projects/2'); await flushPromises()
  resolveOld?.(project); await flushPromises()
  expect(wrapper.text()).toContain('新的授权项目')
  expect(taskApi.statistics).toHaveBeenCalledWith(2)
})
