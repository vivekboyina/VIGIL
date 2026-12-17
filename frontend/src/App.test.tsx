import { act, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { App, previewPath } from './App'
import { Button, Feedback, Input, Skeleton, StatusIndicator } from './components/ui'

const start = (hash = '') =>
  render(
    <MemoryRouter initialEntries={[previewPath + hash]}>
      <App />
    </MemoryRouter>,
  )
beforeEach(() => {
  localStorage.clear()
  window.scrollTo = vi.fn()
})
afterEach(() => vi.restoreAllMocks())

describe('interface library', () => {
  it('opens the internal preview with brand download and all palette roles', async () => {
    start()
    expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('Design system')
    expect(screen.getByRole('link', { name: 'Download SVG' })).toHaveAttribute(
      'download',
      'vigil-lockup.svg',
    )
    await userEvent.click(screen.getByRole('button', { name: 'View palette' }))
    expect(within(screen.getByRole('dialog')).getByText('Operational')).toBeVisible()
  })
  it('persists an explicit appearance across remounts', async () => {
    const view = start()
    await userEvent.click(screen.getByRole('button', { name: 'dark theme' }))
    expect(document.documentElement).toHaveAttribute('data-theme', 'dark')
    view.unmount()
    start()
    expect(screen.getByRole('button', { name: 'dark theme' })).toHaveAttribute('aria-pressed', 'true')
  })
  it('follows changes to system appearance when selected', () => {
    const subscribers = new Set<() => void>()
    let dark = false
    const original = window.matchMedia
    Object.defineProperty(window, 'matchMedia', {
      configurable: true,
      value: () => ({
        get matches() {
          return dark
        },
        addEventListener: (_: string, fn: () => void) => subscribers.add(fn),
        removeEventListener: (_: string, fn: () => void) => subscribers.delete(fn),
      }),
    })
    try {
      start()
      act(() => {
        dark = true
        subscribers.forEach((fn) => fn())
      })
      expect(document.documentElement).toHaveAttribute('data-theme', 'dark')
    } finally {
      Object.defineProperty(window, 'matchMedia', { configurable: true, value: original })
    }
  })
  it('searches by shortcut and navigates to a component category', async () => {
    const user = userEvent.setup()
    start()
    const source = screen.getByRole('button', { name: 'View palette' })
    source.focus()
    await user.keyboard('{Control>}k{/Control}')
    expect(screen.getByRole('textbox', { name: 'Search' })).toHaveFocus()
    await user.keyboard('{Escape}')
    expect(source).toHaveFocus()
    await user.keyboard('{Control>}k{/Control}')
    const input = screen.getByRole('textbox', { name: 'Search' })
    await user.type(input, 'Data')
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Data display' }))
    expect(screen.getByRole('table', { name: 'Monitor state definitions' })).toBeVisible()
    expect(screen.getByRole('link', { name: 'Data display' })).toHaveAttribute(
      'aria-current',
      'location',
    )
  })
  it('restores focus on dialog dismissal and saves validated input', async () => {
    const user = userEvent.setup()
    start()
    const trigger = screen.getByRole('button', { name: 'Open dialog' })
    await user.click(trigger)
    await user.keyboard('{Escape}')
    expect(trigger).toHaveFocus()
    await user.click(trigger)
    const input = screen.getByLabelText('Preview label')
    await user.clear(input)
    expect(screen.getByRole('button', { name: 'Apply label' })).toBeDisabled()
    await user.type(input, 'Edited label{Enter}')
    expect(screen.queryByRole('dialog')).toBeNull()
    expect(screen.getByRole('status')).toHaveTextContent('Applied')
    expect(screen.getByText('Edited label')).toBeVisible()
  })
  it('changes dropdown options with keyboard', async () => {
    const user = userEvent.setup()
    start()
    const trigger = screen.getByRole('button', { name: 'Default size' })
    trigger.focus()
    await user.keyboard('{ArrowDown}{End}{Enter}')
    expect(screen.getByRole('button', { name: 'Compact size' })).toBeVisible()
  })
  it('supports retry, loading and empty examples', async () => {
    const user = userEvent.setup()
    start('#feedback')
    expect(screen.getByRole('alert')).toHaveTextContent('Preview could not load')
    await user.click(screen.getByRole('button', { name: 'Retry preview' }))
    expect(screen.getByRole('status')).toHaveTextContent('Preview loaded')
    await user.click(screen.getByRole('button', { name: 'Success' }))
    await user.click(screen.getByRole('menuitemcheckbox', { name: 'Loading' }))
    expect(screen.getByRole('status')).toHaveTextContent('Loading preview')
    await user.click(screen.getByRole('button', { name: 'Loading' }))
    await user.click(screen.getByRole('menuitemcheckbox', { name: 'Empty' }))
    expect(screen.getByText('No items to display')).toBeVisible()
  })
  it('exposes validation, busy state and textual indicators', () => {
    render(
      <>
        <Input label="Title" error="Title is required" />
        <Button busy>Save</Button>
        <StatusIndicator state="DOWN" />
        <Feedback kind="error" title="Unavailable" />
        <Skeleton label="Loading example" />
      </>,
    )
    expect(screen.getByRole('textbox')).toHaveAccessibleDescription('Title is required')
    expect(screen.getByRole('button')).toBeDisabled()
    expect(screen.getByText('Incident')).toBeVisible()
    expect(screen.getByRole('alert')).toHaveTextContent('Unavailable')
    expect(screen.getByRole('status')).toHaveTextContent('Loading example')
  })
})
