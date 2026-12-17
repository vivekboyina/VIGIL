import { useEffect, useState } from 'react'

export type Appearance = 'light' | 'dark' | 'system'
const key = 'vigil.appearance'
function readPreference(): Appearance {
  try {
    const value = localStorage.getItem(key)
    if (value === 'light' || value === 'dark') return value
  } catch {
    /* System appearance also works with storage disabled. */
  }
  return 'system'
}

export function useAppearance() {
  const [choice, setChoice] = useState<Appearance>(readPreference)
  const [systemDark, setSystemDark] = useState(
    () => window.matchMedia('(prefers-color-scheme: dark)').matches,
  )
  const theme = choice === 'system' ? (systemDark ? 'dark' : 'light') : choice
  useEffect(() => {
    const media = window.matchMedia('(prefers-color-scheme: dark)')
    const update = () => setSystemDark(media.matches)
    const sync = () => setChoice(readPreference())
    update()
    media.addEventListener('change', update)
    window.addEventListener('storage', sync)
    return () => {
      media.removeEventListener('change', update)
      window.removeEventListener('storage', sync)
    }
  }, [])
  useEffect(() => {
    document.documentElement.dataset.theme = theme
  }, [theme])
  function select(next: Appearance) {
    setChoice(next)
    try {
      localStorage.setItem(key, next)
    } catch {
      /* Keep the session preference in memory. */
    }
  }
  return { choice, theme, select }
}
