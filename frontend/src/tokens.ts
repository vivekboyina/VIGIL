export const tokens = [
  ['Canvas', 'canvas', '#fafafa', '#131416'],
  ['Surface', 'surface', '#ffffff', '#1b1c1f'],
  ['Raised', 'raised', '#f2f3f3', '#242629'],
  ['Ink', 'text', '#202323', '#f1f2f2'],
  ['Muted', 'muted', '#5e6365', '#acb0b3'],
  ['Border', 'line', '#dedfe0', '#35373a'],
  ['Zinc', 'edge', '#828689', '#81878a'],
  ['Focus', 'focus', '#1859a9', '#90bcff'],
  ['Operational', 'green', '#196344', '#8cdeb3'],
  ['Incident', 'red', '#a12e35', '#ffa2a7'],
  ['Attention', 'amber', '#83560f', '#e7bd78'],
  ['Action', 'accent', '#222726', '#edf0ef'],
  ['Action text', 'on-accent', '#ffffff', '#1b1e1d'],
] as const
export type Theme = 'light' | 'dark'
export function variables(theme: Theme) {
  return tokens
    .map(([, key, light, dark]) => '  --' + key + ': ' + (theme === 'light' ? light : dark) + ';')
    .join('\n')
}
export const tokenStyles =
  ':root {\n' + variables('light') + '\n}\n:root[data-theme="dark"] {\n' + variables('dark') + '\n}'
