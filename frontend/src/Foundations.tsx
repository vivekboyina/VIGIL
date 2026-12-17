import { useState } from 'react'
import {
  ArrowDownToLine,
  ArrowUpRight,
  Braces,
  Check,
  Copy,
  Palette,
  ScanLine,
  Type,
} from 'lucide-react'
import { Button, Dialog } from './components/ui'
import { tokens, variables, type Theme } from './tokens'

export function TokenInspector({ theme }: { theme: Theme }) {
  const [message, setMessage] = useState('')
  async function copy() {
    try {
      await navigator.clipboard.writeText(':root {\n' + variables(theme) + '\n}')
      setMessage('Copied CSS variables')
    } catch {
      setMessage('Select the CSS below to copy it manually.')
    }
  }
  return (
    <Dialog
      title="Theme tokens"
      description={`CSS custom properties for the ${theme} theme.`}
      onOpenChange={() => setMessage('')}
      trigger={
        <Button variant="primary">
          <Braces />
          Inspect tokens
        </Button>
      }
    >
      <pre className="token-code" tabIndex={0}>
        {':root {\n' + variables(theme) + '\n}'}
      </pre>
      <div className="copy-row">
        <Button onClick={copy}>{message.startsWith('Copied') ? <Check /> : <Copy />}Copy CSS</Button>
        <span role="status">{message}</span>
      </div>
    </Dialog>
  )
}

export function BrandSpecimen() {
  return (
    <section id="brand" aria-label="Brand identity" className="brand-plate">
      <img alt="" className="signal-art" src={import.meta.env.BASE_URL + 'signal-field.svg'} />
      <div className="plate-label">
        <ScanLine size={15} /> Brand identity
      </div>
      <img className="lockup" src={import.meta.env.BASE_URL + 'vigil-lockup.svg'} alt="VIGIL" />
      <div className="plate-foot">
        <span aria-hidden="true">+</span> Primary lockup
      </div>
      <a
        className="asset-link"
        href={import.meta.env.BASE_URL + 'vigil-lockup.svg'}
        download="vigil-lockup.svg"
      >
        <ArrowDownToLine size={14} /> Download SVG
      </a>
    </section>
  )
}

export function Foundations({ theme }: { theme: Theme }) {
  const index = theme === 'light' ? 2 : 3
  const palette = ['text', 'edge', 'line', 'green', 'red'].map((key) =>
    tokens.find((token) => token[1] === key)!,
  )
  return (
    <section aria-labelledby="foundations-heading" className="section">
      <h2 id="foundations-heading">Foundations</h2>
      <div className="foundation-grid">
        <article id="colors" className="spec-card">
          <div className="spec-title">
            <Palette />
            <h3>Color palette</h3>
          </div>
          <div className="palette">
            {palette.map((t) => (
              <div key={t[1]} className="chip">
                <span style={{ background: t[index] }} />
                <strong>{t[1] === 'green' ? 'Signal' : t[0]}</strong>
                <code>{t[index].toUpperCase()}</code>
              </div>
            ))}
          </div>
          <Dialog
            title="Color tokens"
            description={`Semantic roles and their values in the ${theme} theme.`}
            trigger={
              <button className="spec-link">
                View palette <ArrowUpRight />
              </button>
            }
          >
            <dl className="token-list">
              {tokens.map((t) => (
                <div key={t[1]}>
                  <dt>
                    <i style={{ background: t[index] }} />
                    {t[0]}
                  </dt>
                  <dd>{t[index].toUpperCase()}</dd>
                </div>
              ))}
            </dl>
          </Dialog>
        </article>
        <article id="typography" className="spec-card">
          <div className="spec-title">
            <Type />
            <h3>Typography</h3>
          </div>
          <div className="type-spec">
            <span className="glyph">Aa</span>
            <div>
              <strong>Geist Sans</strong>
              <code>Variable · 100–900</code>
            </div>
          </div>
          <Dialog
            title="Type scale"
            description="Geist Sans for interface text and Geist Mono for technical values."
            trigger={
              <button className="spec-link">
                View type scale <ArrowUpRight />
              </button>
            }
          >
            <dl className="scale-list">
              {[
                ['Page title', 26],
                ['Section heading', 18],
                ['Body text', 14],
                ['Metadata', 12],
              ].map(([name, size]) => (
                <div key={name}>
                  <dt style={{ fontSize: size }}>{name}</dt>
                  <dd>{size} px</dd>
                </div>
              ))}
            </dl>
          </Dialog>
        </article>
      </div>
    </section>
  )
}
